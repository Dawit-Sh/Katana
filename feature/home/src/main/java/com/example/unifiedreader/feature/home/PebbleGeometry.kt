package com.example.unifiedreader.feature.home

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.acos
import kotlin.math.atan2
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.math.tan

/** A point of the pie's 200 x 200 box (the disk's centre at 100, 100, y down, like the board's SVG). */
data class PebblePoint(val x: Double, val y: Double) {
    operator fun plus(o: PebblePoint) = PebblePoint(x + o.x, y + o.y)
    operator fun minus(o: PebblePoint) = PebblePoint(x - o.x, y - o.y)
    operator fun times(k: Double) = PebblePoint(x * k, y * k)
    infix fun dot(o: PebblePoint) = x * o.x + y * o.y
    val length: Double get() = hypot(x, y)
    fun unit(): PebblePoint = this * (1.0 / length)
}

/**
 * One piece as drawn: its outline (straight runs and the arcs flattened into short steps, every corner already
 * rounded), the centroid and area of its cut shape before the rounding (where the board puts its label), and the
 * point the cuts meet at ([meet], for nudging a picked piece outward).
 */
data class PebbleShape(
    val outline: List<PebblePoint>,
    val centroid: PebblePoint,
    val area: Double,
    val meet: PebblePoint,
)

/** [pebbleCut]'s pieces, with where its cuts landed (degrees, and the cap's chord off the centre). */
data class PebbleCut(val pieces: List<PebbleShape>, val aA: Double, val aC: Double, val hC: Double)

/** The board's pebbleCut options; null where the board leaves the key out. */
data class PebbleOptions(
    val jOff: Double = 0.45,
    val jA: Double = 211.0,
    val aB: Double = 91.0,
    val capA: Double = 270.0,
    val capL: Double? = null,
    val g: Double = PEBBLE_GAP,
    val ro: Double = 11.0,
    val ri: Double = 4.4,
    val aA: Double? = null,
    val aC: Double? = null,
    val hC: Double? = null,
)

/** The board's PEBCAL: cut A +15.4 deg, cut C +15.81 deg, chord +1.83 against the area-only placing. */
val PebbleCalibration: DoubleArray = doubleArrayOf(15.4, 15.81, 1.83)

/** The board's PEB: measured off the reference pie (its disk = 100). */
val PebbleReference = PebbleOptions(jOff = 0.36, jA = 211.75, aB = 97.8, capA = 277.35, capL = 260.0, g = PEBBLE_GAP, ro = 12.0, ri = 4.4)

const val PEBBLE_RADIUS = 100.0
const val PEBBLE_GAP = 7.4
val PebbleCentre = PebblePoint(100.0, 100.0)

/**
 * The board's pebbleGeom, ported line for line: place the cuts by area with [base], then nudge them by [calibration]
 * against that placing. [base] with capL = null leaves the cap's own side out (the retry the plan asks for).
 */
fun pebbleGeom(shares: DoubleArray, calibration: DoubleArray = PebbleCalibration, base: PebbleOptions = PebbleReference): PebbleCut {
    val first = pebbleCut(shares, base)
    return pebbleCut(
        shares,
        base.copy(aA = first.aA + calibration[0], aC = first.aC + calibration[1], hC = first.hC + calibration[2]),
    )
}

/**
 * The board's pebbleCut, ported line for line: one round disk cut by straight cuts that all start from one point
 * off the centre, the smallest piece a cap cut off the big one, one even gap [PebbleOptions.g] between every
 * piece, every corner rounded (small where the cuts meet, wide at the rim). [shares] are four, big to small,
 * summing to 1. Throws [IllegalStateException] where the board's script would have failed (a corner it can't round,
 * two corners with no side in common): the caller falls back.
 */
@Suppress("CyclomaticComplexMethod", "LongMethod")
fun pebbleCut(shares: DoubleArray, o: PebbleOptions = PebbleOptions()): PebbleCut {
    require(shares.size == 4) { "The pebble pie cuts four pieces." }
    val r = PEBBLE_RADIUS
    val centre = PebbleCentre
    val g = o.g
    val area = PI * r * r
    val aB = o.aB * DEG
    val jA = o.jA * DEG
    val capN = dir(o.capA * DEG)
    var jOff = o.jOff
    var meet = centre
    fun rho(a: Double): Double {
        val d = meet - centre
        val u = dir(a)
        val b = d dot u
        val c = (d dot d) - r * r
        return -b + sqrt(b * b - c)
    }
    fun wedge(a0: Double, a1: Double): Double {
        val n = max(16, ceil((a1 - a0) / (0.25 * DEG)).toInt())
        val h = (a1 - a0) / n
        var s = 0.0
        for (i in 0 until n) {
            val rr = rho(a0 + (i + 0.5) * h)
            s += rr * rr * h / 2
        }
        return s
    }
    fun solve(a0: Double, t: Double): Double {
        var lo = a0
        var hi = a0 + TAU
        repeat(BISECTIONS) {
            val m = (lo + hi) / 2
            if (wedge(a0, m) < t) lo = m else hi = m
        }
        return (lo + hi) / 2
    }
    var aA = 0.0
    var aC = 0.0
    // The big piece's corner at the meeting point must stay under 170 deg: very small pieces move the point further out.
    for (k in 0 until JOFF_STEPS) {
        meet = centre + dir(jA) * (jOff * r)
        aA = solve(aB, shares[1] * area)
        aC = solve(aA, shares[2] * area)
        if (aB + TAU - aC < BIG_CORNER_LIMIT * DEG || jOff > JOFF_MAX) break
        jOff += JOFF_STEP
    }
    if (o.aA != null && o.aC != null) {
        aA = o.aA * DEG
        aC = o.aC * DEG
    }
    val bigW = wedgePolygon(meet, aC, aB + TAU, ::rho)
    var lo = -r
    var hi = r
    repeat(BISECTIONS) {
        val h = (lo + hi) / 2
        if (shoelace(clip(bigW, capN, (capN dot centre) + h)).area > shares[3] * area) lo = h else hi = h
    }
    val hC = (capN dot centre) + (o.hC ?: ((lo + hi) / 2))
    fun ray(a: Double, end: Boolean): HalfPlane {
        val u = dir(a)
        val n = if (end) PebblePoint(u.y, -u.x) else PebblePoint(-u.y, u.x)
        return HalfPlane(n, (n dot meet) + g / 2, ray = true)
    }
    // The cap's own left side: from where cut C meets the chord, steeper than cut C; the 10% piece shares that line.
    var capSide = ray(aC, end = false)
    var sideCut: HalfPlane? = null
    val capL = o.capL
    if (capL != null && (((aC - capL * DEG) % TAU) + TAU) % TAU < PI) {
        val uc = dir(aC)
        val t = (hC - (capN dot meet)) / (capN dot uc)
        val pm = meet + uc * t
        val u = dir(capL * DEG)
        val n = PebblePoint(-u.y, u.x)
        capSide = HalfPlane(n, (n dot pm) + g / 2, ray = false)
        sideCut = HalfPlane(n * -1.0, -(n dot pm) + g / 2, ray = false)
    }
    val pieces = listOf(
        listOf(ray(aC, end = false), ray(aB, end = true), HalfPlane(capN * -1.0, -hC + g / 2, ray = false)),
        listOf(ray(aB, end = false), ray(aA, end = true)),
        listOfNotNull(ray(aA, end = false), ray(aC, end = true), sideCut),
        listOf(capSide, ray(aB, end = true), HalfPlane(capN, hC + g / 2, ray = false)),
    )
    val shapes = pieces.map { planes -> roundedPiece(planes, meet, o.ri, o.ro) }
    return PebbleCut(pieces = shapes, aA = aA / DEG, aC = aC / DEG, hC = hC - (capN dot centre))
}

/** The board's straight-cut half-plane: the points p with n · p >= c; [ray] when it is a cut through the meeting point. */
internal data class HalfPlane(val n: PebblePoint, val c: Double, val ray: Boolean)

/**
 * The board's per-piece step: the disk cut by [planes], its corners found and sorted, each rounded ([ri] where two
 * cuts through the meeting point meet, [ro] elsewhere), the arcs flattened.
 */
@Suppress("CyclomaticComplexMethod", "LongMethod")
internal fun roundedPiece(planes: List<HalfPlane>, meet: PebblePoint, ri: Double, ro: Double): PebbleShape {
    val r = PEBBLE_RADIUS
    val centre = PebbleCentre
    fun ok(p: PebblePoint, skip: Set<Int>): Boolean =
        planes.withIndex().all { (i, h) -> i in skip || (h.n dot p) >= h.c - EPS } && (p - centre).length <= r + EPS

    data class Corner(val p: PebblePoint, val edges: List<Int>)
    val corners = mutableListOf<Corner>()
    for (i in planes.indices) {
        for (j in i + 1 until planes.size) {
            val p = lineCross(planes[i], planes[j]) ?: continue
            if (ok(p, setOf(i, j))) corners += Corner(p, listOf(i, j))
        }
    }
    planes.forEachIndexed { i, h ->
        val dd = h.c - (h.n dot centre)
        if (abs(dd) >= r) return@forEachIndexed
        val q = centre + h.n * dd
        val w = PebblePoint(-h.n.y, h.n.x)
        val s = sqrt(r * r - dd * dd)
        listOf(q + w * s, q - w * s).forEach { p -> if (ok(p, setOf(i))) corners += Corner(p, listOf(i, RIM)) }
    }
    var poly = diskPolygon()
    planes.forEach { h -> poly = clip(poly, h.n, h.c) }
    val cut = shoelace(poly)
    if (corners.size < 2) return PebbleShape(emptyList(), cut.centroid, cut.area, meet)

    val mean = corners.fold(PebblePoint(0.0, 0.0)) { s, v -> s + v.p } * (1.0 / corners.size)
    val v = corners.sortedBy { atan2(it.p.y - mean.y, it.p.x - mean.x) }
    val n = v.size
    fun angleOf(p: PebblePoint) = atan2(p.y - centre.y, p.x - centre.x)
    val edge = IntArray(n) { k ->
        val a = v[k]
        val b = v[(k + 1) % n]
        val both = a.edges.filter { it in b.edges }
        when {
            both.isEmpty() -> error("Two corners of a pebble piece share no side.")
            both.size < 2 -> both[0]
            else -> {
                val mid = centre + dir(angleOf(a.p) + ((angleOf(b.p) - angleOf(a.p) + TAU) % TAU) / 2) * r
                if (planes.all { h -> (h.n dot mid) >= h.c - EPS }) RIM else both.first { it != RIM }
            }
        }
    }
    fun edgeLength(k: Int): Double {
        val a = v[k].p
        val b = v[(k + 1) % n].p
        return if (edge[k] == RIM) r * ((angleOf(b) - angleOf(a) + TAU) % TAU) else (b - a).length
    }

    val fillets = List(n) { k ->
        val kp = (k - 1 + n) % n
        val ei = edge[kp]
        val eo = edge[k]
        val li = edgeLength(kp)
        val lo = edgeLength(k)
        val at = v[k].p
        when {
            ei != RIM && eo != RIM -> cornerFillet(v[kp].p, at, v[(k + 1) % n].p, if (planes[ei].ray && planes[eo].ray) ri else ro, li, lo)
            eo == RIM -> rimFillet(planes[ei], at, ro, min(li, lo)) ?: error("A pebble corner can't be rounded.")
            else -> rimFillet(planes[eo], at, ro, min(li, lo))?.let { Fillet(it.r, it.to, it.ti) }
                ?: error("A pebble corner can't be rounded.")
        }
    }
    val outline = mutableListOf(fillets[0].to)
    for (k in 0 until n) {
        val nk = (k + 1) % n
        val a = fillets[k].to
        val b = fillets[nk].ti
        if (edge[k] == RIM) {
            appendRim(outline, a, b)
        } else {
            outline += b
        }
        appendFillet(outline, b, fillets[nk].to, fillets[nk].r)
    }
    return PebbleShape(outline = outline.dropLast(1), centroid = cut.centroid, area = cut.area, meet = meet)
}

/** A rounded corner: its radius, where it leaves the side coming in ([ti]) and joins the side going out ([to]). */
internal data class Fillet(val r: Double, val ti: PebblePoint, val to: PebblePoint)

/**
 * The board's lc: a corner between the straight side [h] and the rim, a circle touching both, made smaller until both
 * touch points lie within half of [limit] of the corner [at]. Comes in on the side, goes out on the rim; null where the
 * board's script found none.
 */
internal fun rimFillet(h: HalfPlane, at: PebblePoint, r0: Double, limit: Double): Fillet? {
    val r = PEBBLE_RADIUS
    val centre = PebbleCentre
    var rr = r0
    repeat(FILLET_TRIES) {
        val dd = h.c + rr - (h.n dot centre)
        val s2 = (r - rr) * (r - rr) - dd * dd
        if (s2 >= 0) {
            val q = centre + h.n * dd
            val w = PebblePoint(-h.n.y, h.n.x)
            val s = sqrt(s2)
            val f1 = q + w * s
            val f2 = q - w * s
            val f = if ((f1 - at).length < (f2 - at).length) f1 else f2
            val tl = f - h.n * rr
            val tc = centre + (f - centre) * (r / (r - rr))
            if (((tl - at).length <= limit * 0.5 && (tc - at).length <= limit * 0.5) || rr < MIN_FILLET) return Fillet(rr, tl, tc)
        }
        rr *= FILLET_SHRINK
    }
    return null
}

/** The board's corner between two straight sides: radius [r0], smaller when it would take more than half a side. */
internal fun cornerFillet(prev: PebblePoint, at: PebblePoint, next: PebblePoint, r0: Double, li: Double, lo: Double): Fillet {
    val ui = (at - prev).unit()
    val uo = (next - at).unit()
    val th = acos((-(ui dot uo)).coerceIn(-1.0, 1.0))
    var rr = r0
    var t = rr / tan(th / 2)
    val tm = min(li, lo) * 0.5
    if (t > tm) {
        t = tm
        rr = t * tan(th / 2)
    }
    return Fillet(rr, at - ui * t, at + uo * t)
}

/** The rim from [a] to [b], clockwise on screen (the board's sweep 1), in steps of at most [RIM_STEP_DEG]. */
internal fun appendRim(out: MutableList<PebblePoint>, a: PebblePoint, b: PebblePoint) {
    val c = PebbleCentre
    val a0 = atan2(a.y - c.y, a.x - c.x)
    val sweep = (atan2(b.y - c.y, b.x - c.x) - a0 + TAU) % TAU
    val steps = max(2, ceil(sweep / (RIM_STEP_DEG * DEG)).toInt())
    for (i in 1 until steps) out += c + dir(a0 + sweep * i / steps) * PEBBLE_RADIUS
    out += b
}

/** A small corner arc of radius [r] from [a] to [b], clockwise on screen (the board's "A r r 0 0 1"). */
internal fun appendFillet(out: MutableList<PebblePoint>, a: PebblePoint, b: PebblePoint, r: Double) {
    val chord = b - a
    val d = chord.length
    if (d < 1e-9 || r < 1e-9) {
        out += b
        return
    }
    val u = chord * (1.0 / d)
    val h = sqrt(max(0.0, r * r - d * d / 4))
    val c = a + chord * 0.5 + PebblePoint(-u.y, u.x) * h
    val a0 = atan2(a.y - c.y, a.x - c.x)
    val sweep = (atan2(b.y - c.y, b.x - c.x) - a0 + TAU) % TAU
    val steps = max(2, ceil(sweep / (FILLET_STEP_DEG * DEG)).toInt())
    val rr = (a - c).length
    for (i in 1 until steps) out += c + dir(a0 + sweep * i / steps) * rr
    out += b
}

internal data class Shoelace(val area: Double, val centroid: PebblePoint)

internal fun shoelace(pts: List<PebblePoint>): Shoelace {
    if (pts.size < 3) return Shoelace(0.0, PebbleCentre)
    var s = 0.0
    var cx = 0.0
    var cy = 0.0
    for (i in pts.indices) {
        val p = pts[i]
        val q = pts[(i + 1) % pts.size]
        val k = p.x * q.y - q.x * p.y
        s += k
        cx += (p.x + q.x) * k
        cy += (p.y + q.y) * k
    }
    if (abs(s) < 1e-12) return Shoelace(0.0, PebbleCentre)
    return Shoelace(abs(s) / 2, PebblePoint(cx / (3 * s), cy / (3 * s)))
}

/** Keeps the part of [pts] with n · p >= c (Sutherland-Hodgman, like the board's clip). */
internal fun clip(pts: List<PebblePoint>, n: PebblePoint, c: Double): List<PebblePoint> {
    val out = ArrayList<PebblePoint>(pts.size + 2)
    for (i in pts.indices) {
        val p = pts[i]
        val q = pts[(i + 1) % pts.size]
        val dp = (n dot p) - c
        val dq = (n dot q) - c
        if (dp >= 0) out += p
        if ((dp >= 0) != (dq >= 0)) out += p + (q - p) * (dp / (dp - dq))
    }
    return out
}

internal fun diskPolygon(): List<PebblePoint> = List(DISK_POINTS) { i -> PebbleCentre + dir(i * TAU / DISK_POINTS) * PEBBLE_RADIUS }

internal fun dir(a: Double) = PebblePoint(cos(a), sin(a))

private fun lineCross(a: HalfPlane, b: HalfPlane): PebblePoint? {
    val det = a.n.x * b.n.y - a.n.y * b.n.x
    return if (abs(det) < 1e-9) null else PebblePoint((a.c * b.n.y - b.c * a.n.y) / det, (a.n.x * b.c - b.n.x * a.c) / det)
}

private fun wedgePolygon(meet: PebblePoint, a0: Double, a1: Double, rho: (Double) -> Double): List<PebblePoint> {
    val pts = mutableListOf(meet)
    val n = ceil((a1 - a0) / DEG).toInt()
    for (i in 0..n) {
        val a = a0 + (a1 - a0) * i / n
        pts += meet + dir(a) * rho(a)
    }
    return pts
}

internal const val TAU = 2 * PI
internal const val DEG = PI / 180
private const val RIM = -1
private const val EPS = 1e-6
private const val BISECTIONS = 46
private const val JOFF_STEPS = 40
private const val JOFF_STEP = 0.015
private const val JOFF_MAX = 0.8
private const val BIG_CORNER_LIMIT = 170.0
private const val FILLET_TRIES = 40
private const val FILLET_SHRINK = 0.88
private const val MIN_FILLET = 0.4
private const val DISK_POINTS = 720
private const val RIM_STEP_DEG = 1.5
private const val FILLET_STEP_DEG = 6.0
