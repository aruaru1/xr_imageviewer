package com.example.stereoviewer

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.hypot
import kotlin.math.roundToInt
import kotlin.math.sqrt
import kotlin.random.Random
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive

/** Translation is applied after rotation and uniform scaling around the right image center. */
data class StereoAdjustment(
    val dx: Int = 0,
    val dy: Int = 0,
    val rollDegrees: Float = 0f,
    val scale: Float = 1f,
)

data class StereoAlignment(
    val adjustment: StereoAdjustment,
    val matches: Int,
    val disparityFraction: Float,
)

object StereoAligner {
    private const val PATCH = 4
    private const val MARGIN = PATCH + 3
    private const val GRID_X = 8
    private const val GRID_Y = 6
    private const val PER_CELL = 4
    private const val RESIDUAL = 0.9
    private const val MAX_ANALYSIS_EDGE = 640

    /**
     * Receives equally sized grayscale sample grids on the same pixel scale. Returns null when
     * visual evidence does not support a shared vertical correction.
     */
    suspend fun estimate(
        left: IntArray,
        leftWidth: Int,
        leftHeight: Int,
        right: IntArray,
        rightWidth: Int,
        rightHeight: Int,
        pixelsPerSample: Float = 1f,
    ): StereoAlignment? {
        if (leftWidth != rightWidth || leftHeight != rightHeight ||
            minOf(leftWidth, leftHeight) < 48 || maxOf(leftWidth, leftHeight) > MAX_ANALYSIS_EDGE ||
            left.size != leftWidth * leftHeight || right.size != leftWidth * leftHeight ||
            !pixelsPerSample.isFinite() || pixelsPerSample <= 0f
        ) return null
        val context = currentCoroutineContext()
        val width = leftWidth
        val height = leftHeight
        val first = features(left, width, height) { context.ensureActive() }
        val second = features(right, width, height) { context.ensureActive() }
        if (first.size < 12 || second.size < 12) return null
        val pairs = match(first, second, right, width, height) { context.ensureActive() }
        if (pairs.size < 12) return null
        val fit = robustModel(pairs, width, height) ?: return null
        val alignedDx = fit.inliers.map { it.dx - fit.model.a * it.x + fit.model.b * it.y }.sorted()
        val near = quantile(alignedDx, 0.95)
        val edge = fit.inliers.filter { abs(it.x) >= width * 0.38 }
            .map { it.dx - fit.model.a * it.x + fit.model.b * it.y }.sorted()
        val convergence = maxOf(near, if (edge.size >= 5) quantile(edge, 0.90) else near)
        val span = quantile(alignedDx, 0.95) - quantile(alignedDx, 0.05)
        val angle = atan2(fit.model.b, 1 + fit.model.a)
        val scale = hypot(1 + fit.model.a, fit.model.b)
        // A lower bound on an axis-aligned crop, accounting for worst-case corner movement.
        val horizontalLoss = abs(convergence) + abs(fit.model.b) * height + abs(fit.model.a) * width
        val verticalLoss = abs(fit.model.offset) + abs(fit.model.b) * width + abs(fit.model.a) * height
        if ((1 - horizontalLoss / width) * (1 - verticalLoss / height) < 0.60) return null
        context.ensureActive()
        return StereoAlignment(
            StereoAdjustment(
                dx = (convergence * pixelsPerSample).roundToInt(),
                dy = (fit.model.offset * pixelsPerSample).roundToInt(),
                rollDegrees = (angle * 180 / PI).toFloat(),
                scale = scale.toFloat(),
            ),
            fit.inliers.size,
            (span / width).toFloat(),
        )
    }

    private data class Feature(val x: Int, val y: Int, val patch: FloatArray)
    private data class Pairing(val x: Double, val y: Double, val dx: Double, val dy: Double)
    private data class Model(val offset: Double, val b: Double = 0.0, val a: Double = 0.0) {
        fun residual(pair: Pairing): Double = pair.dy - offset - b * pair.x - a * pair.y
        fun reasonable(): Boolean =
            abs(atan2(b, 1 + a)) <= 5 * PI / 180 && abs(hypot(1 + a, b) - 1) <= 0.03
    }
    private data class Fit(val model: Model, val inliers: List<Pairing>, val squaredError: Double)

    private fun features(
        pixels: IntArray, width: Int, height: Int, checkCancellation: () -> Unit,
    ): List<Feature> {
        val scores = FloatArray(pixels.size)
        for (y in MARGIN until height - MARGIN) {
            if (y % 16 == 0) checkCancellation()
            for (x in MARGIN until width - MARGIN) {
                var xx = 0
                var yy = 0
                var xy = 0
                for (v in -2..2) {
                    var index = (y + v) * width + x - 2
                    repeat(5) {
                        val horizontal = pixels[index + 1] - pixels[index - 1]
                        val vertical = pixels[index + width] - pixels[index - width]
                        xx += horizontal * horizontal
                        yy += vertical * vertical
                        xy += horizontal * vertical
                        index++
                    }
                }
                val diff = (xx - yy).toDouble()
                val term = sqrt(diff * diff + 4.0 * xy * xy)
                scores[y * width + x] = ((xx + yy - term) * 0.5).toFloat()
            }
        }

        val features = mutableListOf<Feature>()
        for (row in 0 until GRID_Y) {
            checkCancellation()
            for (col in 0 until GRID_X) {
                repeat(PER_CELL) {
                    var strongest = 2600f
                    var best = -1
                    for (y in maxOf(MARGIN, row * height / GRID_Y) until minOf(height - MARGIN, (row + 1) * height / GRID_Y)) {
                        for (x in maxOf(MARGIN, col * width / GRID_X) until minOf(width - MARGIN, (col + 1) * width / GRID_X)) {
                            val index = y * width + x
                            if (scores[index] > strongest) {
                                strongest = scores[index]
                                best = index
                            }
                        }
                    }
                    if (best >= 0) {
                        val x = best % width
                        val y = best / width
                        val patch = descriptor(pixels, width, x, y)
                        if (patch != null) features.add(Feature(x, y, patch))
                        for (v in y - PATCH..y + PATCH) for (u in x - PATCH..x + PATCH) {
                            scores[v * width + u] = 0f
                        }
                    }
                }
            }
        }
        return features
    }

    /** Zero-mean, unit-length patches make the dot product a normalized correlation. */
    private fun descriptor(pixels: IntArray, width: Int, x: Int, y: Int): FloatArray? {
        val side = PATCH * 2 + 1
        val result = FloatArray(side * side)
        var index = 0
        var sum = 0
        var square = 0
        for (v in y - PATCH..y + PATCH) for (u in x - PATCH..x + PATCH) {
            val value = pixels[v * width + u]
            result[index++] = value.toFloat()
            sum += value
            square += value * value
        }
        val mean = sum.toFloat() / result.size
        val energy = square - sum * mean
        if (energy < result.size * 7 * 7) return null
        val inverseNorm = 1f / sqrt(energy)
        for (i in result.indices) result[i] = (result[i] - mean) * inverseNorm
        return result
    }

    private fun correlate(a: FloatArray, b: FloatArray): Float {
        var score = 0f
        for (i in a.indices) score += a[i] * b[i]
        return score
    }

    private class Candidate {
        var best = -1
        private var score = -1f
        private var rival = -1f

        fun offer(index: Int, correlation: Float) {
            if (correlation > score) {
                rival = score
                score = correlation
                best = index
            } else if (correlation > rival) {
                rival = correlation
            }
        }

        fun reliable(): Boolean = best >= 0 && score >= 0.74f && score - rival >= 0.025f &&
            (1f - score) <= 0.78f * (1f - rival)
    }

    private fun match(
        left: List<Feature>, right: List<Feature>, pixels: IntArray, width: Int, height: Int,
        checkCancellation: () -> Unit,
    ): List<Pairing> {
        val fromLeft = Array(left.size) { Candidate() }
        val fromRight = Array(right.size) { Candidate() }
        for ((i, a) in left.withIndex()) {
            if (i % 8 == 0) checkCancellation()
            for ((j, b) in right.withIndex()) {
                if (abs(a.x - b.x) > width * 0.30 || abs(a.y - b.y) > height * 0.13) continue
                val correlation = correlate(a.patch, b.patch)
                fromLeft[i].offer(j, correlation)
                fromRight[j].offer(i, correlation)
            }
        }
        return left.mapIndexedNotNull { i, a ->
            val candidate = fromLeft[i]
            if (!candidate.reliable()) return@mapIndexedNotNull null
            val j = candidate.best
            if (!fromRight[j].reliable() || fromRight[j].best != i) return@mapIndexedNotNull null
            val b = right[j]
            fun score(dx: Int, dy: Int): Float =
                descriptor(pixels, width, b.x + dx, b.y + dy)?.let { correlate(a.patch, it) } ?: -1f
            var bestX = 0
            var bestY = 0
            var peak = score(0, 0)
            for (y in -1..1) for (x in -1..1) {
                val correlation = score(x, y)
                if (correlation > peak) { bestX = x; bestY = y; peak = correlation }
            }
            val x = b.x + bestX + peakOffset(score(bestX - 1, bestY), peak, score(bestX + 1, bestY))
            val y = b.y + bestY + peakOffset(score(bestX, bestY - 1), peak, score(bestX, bestY + 1))
            Pairing(x - width / 2.0, y - height / 2.0, a.x - x, a.y - y)
        }
    }

    private fun peakOffset(before: Float, middle: Float, after: Float): Double {
        val curvature = before - 2 * middle + after
        if (curvature >= -0.0001f) return 0.0
        return ((before - after) / (2 * curvature)).coerceIn(-0.5f, 0.5f).toDouble()
    }

    private fun robustModel(matches: List<Pairing>, width: Int, height: Int): Fit? {
        fun evaluate(model: Model): Fit {
            val inliers = matches.filter { abs(model.residual(it)) <= RESIDUAL }
            return Fit(model, inliers, inliers.sumOf { val e = model.residual(it); e * e })
        }
        val translation = matches.maxWithOrNull { p, q ->
            val a = matches.count { abs(it.dy - p.dy) <= RESIDUAL }
            val b = matches.count { abs(it.dy - q.dy) <= RESIDUAL }
            a.compareTo(b)
        } ?: return null
        val initialShift = evaluate(Model(translation.dy))
        val shift = evaluate(Model(quantile(initialShift.inliers.map { it.dy }.sorted(), 0.5)))

        var best = shift
        val random = Random(193)
        repeat(320) {
            val sample = List(3) { matches[random.nextInt(matches.size)] }
            if (sample.distinct().size < 3) return@repeat
            val model = leastSquares(sample) ?: return@repeat
            if (!model.reasonable()) return@repeat
            val fit = evaluate(model)
            if (fit.inliers.size > best.inliers.size ||
                fit.inliers.size == best.inliers.size && fit.squaredError < best.squaredError) best = fit
        }
        if (best.model != shift.model) {
            repeat(2) {
                val refined = leastSquares(best.inliers) ?: return@repeat
                if (refined.reasonable()) {
                    val fit = evaluate(refined)
                    if (fit.inliers.size >= best.inliers.size - 1) best = fit
                }
            }
            val broad = covered(best.inliers, width, height, 0.50)
            val shiftNoise = sqrt(shift.squaredError / shift.inliers.size)
            val fittedNoise = sqrt(best.squaredError / best.inliers.size)
            val meaningful = abs(best.model.b) >= 0.0018 || abs(best.model.a) >= 0.0014
            if (!broad || best.inliers.size < 20 || !meaningful ||
                best.inliers.size < shift.inliers.size + 3 && fittedNoise >= shiftNoise * 0.78) best = shift
        }
        if (best.inliers.size < 12 || best.inliers.size < matches.size * 0.55 ||
            sqrt(best.squaredError / best.inliers.size) > 0.52 ||
            !covered(best.inliers, width, height, 0.36)
        ) return null
        return best
    }

    private fun covered(matches: List<Pairing>, width: Int, height: Int, span: Double): Boolean {
        if (matches.isEmpty()) return false
        val horizontal = matches.maxOf { it.x } - matches.minOf { it.x }
        val vertical = matches.maxOf { it.y } - matches.minOf { it.y }
        val quadrants = matches.groupingBy { (if (it.x >= 0) 1 else 0) + (if (it.y >= 0) 2 else 0) }.eachCount()
        return horizontal >= width * span && vertical >= height * span && quadrants.values.count { it >= 2 } >= 3
    }

    private fun leastSquares(points: List<Pairing>): Model? {
        if (points.size < 3) return null
        val centerX = points.map { it.x }.average()
        val centerY = points.map { it.y }.average()
        val centerD = points.map { it.dy }.average()
        var xx = 0.0
        var xy = 0.0
        var yy = 0.0
        var xd = 0.0
        var yd = 0.0
        for (point in points) {
            val x = point.x - centerX
            val y = point.y - centerY
            val d = point.dy - centerD
            xx += x * x
            xy += x * y
            yy += y * y
            xd += x * d
            yd += y * d
        }
        val determinant = xx * yy - xy * xy
        if (determinant <= 1e-5 || determinant < xx * yy * 0.025) return null
        val b = (xd * yy - yd * xy) / determinant
        val a = (yd * xx - xd * xy) / determinant
        return Model(centerD - b * centerX - a * centerY, b, a)
    }

    private fun quantile(sorted: List<Double>, fraction: Double): Double {
        val index = sorted.lastIndex * fraction
        val lower = floor(index).toInt()
        val upper = ceil(index).toInt()
        return sorted[lower] + (sorted[upper] - sorted[lower]) * (index - lower)
    }
}
