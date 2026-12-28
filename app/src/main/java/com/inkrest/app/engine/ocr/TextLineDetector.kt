package com.inkrest.app.engine.ocr

import android.graphics.Bitmap
import com.inkrest.app.engine.OpenCvBackground
import com.inkrest.app.engine.OpenCvRecoveryOps
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import org.opencv.android.OpenCVLoader
import org.opencv.android.Utils
import org.opencv.core.Core
import org.opencv.core.Mat
import org.opencv.core.Size
import org.opencv.imgproc.Imgproc

data class DetectedWordRegion(
    val left: Int,
    val top: Int,
    val right: Int,
    val bottom: Int,
)

data class DetectedLineRegion(
    val left: Int,
    val top: Int,
    val right: Int,
    val bottom: Int,
    val columnIndex: Int = 0,
    val words: List<DetectedWordRegion> = emptyList(),
) {
    val width: Int get() = right - left
    val height: Int get() = bottom - top
}

data class TextDetectionResult(
    val lines: List<DetectedLineRegion>,
    val imageWidth: Int,
    val imageHeight: Int,
    val inkCoverage: Float,
    val suppressedRulingPixels: Int,
) {
    val lineCount: Int get() = lines.size
}

/**
 * Handwriting-aware text-line detector.
 *
 * Detection is independent from OCR: printed ML Kit boxes are not used as the only proposal
 * source. The detector:
 *  1. flat-fields illumination (shadows and notebook gradients) on luminance;
 *  2. removes long thin horizontal/vertical ruled and margin lines with directional openings;
 *  3. thresholds with a Sauvola-style local threshold plus minimum contrast floor so faint
 *     handwriting is detected without turning paper grain or ruling into text;
 *  4. groups connected text strokes into line boxes with vertical overlap / gap merging, keeps
 *     punctuation attached to its line, and orders two-page notebook spreads left page then
 *     right page;
 *  5. emits conservative word regions (gap-based; connected cursive may remain one word).
 *
 * All coordinates are returned in the original bitmap coordinate system.
 */
class TextLineDetector {
    fun detect(bitmap: Bitmap): TextDetectionResult {
        check(OpenCVLoader.initLocal()) { "OpenCV native library could not be loaded" }
        if (bitmap.width < MIN_IMAGE_SIDE || bitmap.height < MIN_IMAGE_SIDE) {
            return TextDetectionResult(emptyList(), bitmap.width, bitmap.height, 0f, 0)
        }
        val longest = max(bitmap.width, bitmap.height)
        val scale = min(1f, DETECTION_MAX_DIMENSION / longest.toFloat())
        val workWidth = max(1, (bitmap.width * scale).roundToInt())
        val workHeight = max(1, (bitmap.height * scale).roundToInt())
        val working = if (scale < 1f) {
            Bitmap.createScaledBitmap(bitmap, workWidth, workHeight, true)
        } else {
            bitmap
        }
        val rgba = Mat()
        val rgb = Mat()
        val gray = Mat()
        val background = Mat()
        val normalized = Mat()
        val denoised = Mat()
        val rawMask = Mat()
        val rulingHorizontal = Mat()
        val rulingVertical = Mat()
        val ruling = Mat()
        val cleanMask = Mat()
        val dilated = Mat()
        val labels = Mat()
        val stats = Mat()
        val centroids = Mat()
        try {
            Utils.bitmapToMat(working, rgba)
            Imgproc.cvtColor(rgba, rgb, Imgproc.COLOR_RGBA2RGB)
            Imgproc.cvtColor(rgb, gray, Imgproc.COLOR_RGB2GRAY)
            OpenCvBackground.estimate(gray, background)
            OpenCvBackground.normalize(gray, background, normalized)
            OpenCvRecoveryOps.bilateralDenoise(normalized, 5, 16.0, 2.5, denoised)

            val localRadius = max(11, min(workWidth, workHeight) / 45)
            val threshold = OpenCvRecoveryOps.sauvolaLocalThreshold(
                gray = denoised,
                radius = localRadius,
                k = 0.22,
                minContrast = 10.0,
            )
            try {
                threshold.copyTo(rawMask)
            } finally {
                threshold.release()
            }

            val horizontalLength = max(40, workWidth / 6)
            val verticalLength = max(40, workHeight / 6)
            val horizontalKernel = Imgproc.getStructuringElement(
                Imgproc.MORPH_RECT,
                Size(horizontalLength.toDouble(), 1.0),
            )
            val verticalKernel = Imgproc.getStructuringElement(
                Imgproc.MORPH_RECT,
                Size(1.0, verticalLength.toDouble()),
            )
            try {
                Imgproc.morphologyEx(rawMask, rulingHorizontal, Imgproc.MORPH_OPEN, horizontalKernel)
                Imgproc.morphologyEx(rawMask, rulingVertical, Imgproc.MORPH_OPEN, verticalKernel)
            } finally {
                horizontalKernel.release()
                verticalKernel.release()
            }
            Core.max(rulingHorizontal, rulingVertical, ruling)
            val suppressedRulingPixels = Core.countNonZero(ruling)
            Core.subtract(rawMask, ruling, cleanMask)
            val inkCoverage = Core.countNonZero(cleanMask).toFloat() /
                (workWidth * workHeight).toFloat().coerceAtLeast(1f)

            val groupWidth = max(9, workWidth / 110)
            val groupKernel = Imgproc.getStructuringElement(
                Imgproc.MORPH_RECT,
                Size(groupWidth.toDouble(), 3.0),
            )
            try {
                Imgproc.dilate(cleanMask, dilated, groupKernel)
            } finally {
                groupKernel.release()
            }

            Imgproc.connectedComponentsWithStats(dilated, labels, stats, centroids)
            val boxes = ArrayList<Box>()
            val totalPixels = (workWidth * workHeight).toFloat().coerceAtLeast(1f)
            val componentCount = stats.rows()
            val data = DoubleArray(5)
            for (component in 1 until componentCount) {
                stats.get(component, 0, data)
                val left = data[0].toInt()
                val top = data[1].toInt()
                val width = data[2].toInt()
                val height = data[3].toInt()
                val area = data[4].toDouble()
                if (width < 2 || height < 2) continue
                if (area < 4.0) continue
                if (area > totalPixels * 0.35) continue
                val right = left + width
                val bottom = top + height
                // Huge components touching page edges are usually desk/background, not text.
                if (width > workWidth * 0.92 && height > workHeight * 0.08) continue
                if (height > workHeight * 0.30) continue
                boxes.add(Box(left, top, right, bottom))
            }
            val merged = mergeLineBoxes(boxes, workWidth, workHeight)
            val ordered = orderReadingLines(merged, workWidth)
            val inverse = if (scale > 0f) 1f / scale else 1f
            val resultLines = ordered.map { box ->
                val left = (box.left * inverse).roundToInt().coerceIn(0, bitmap.width - 1)
                val top = (box.top * inverse).roundToInt().coerceIn(0, bitmap.height - 1)
                val right = (box.right * inverse).roundToInt().coerceIn(left + 1, bitmap.width)
                val bottom = (box.bottom * inverse).roundToInt().coerceIn(top + 1, bitmap.height)
                val words = extractWords(cleanMask, box, inverse, bitmap.width, bitmap.height)
                DetectedLineRegion(
                    left = left,
                    top = top,
                    right = right,
                    bottom = bottom,
                    columnIndex = box.columnIndex,
                    words = words,
                )
            }
            return TextDetectionResult(
                lines = resultLines,
                imageWidth = bitmap.width,
                imageHeight = bitmap.height,
                inkCoverage = inkCoverage.coerceIn(0f, 1f),
                suppressedRulingPixels = suppressedRulingPixels,
            )
        } finally {
            rgba.release()
            rgb.release()
            gray.release()
            background.release()
            normalized.release()
            denoised.release()
            rawMask.release()
            rulingHorizontal.release()
            rulingVertical.release()
            ruling.release()
            cleanMask.release()
            dilated.release()
            labels.release()
            stats.release()
            centroids.release()
            if (working !== bitmap) working.recycle()
        }
    }

    /**
     * Groups ink components into line boxes. Components on the same line overlap vertically or
     * are separated by a word-sized horizontal gap; a line is never allowed to swallow a
     * separate column or an adjacent ruled/blank band.
     */
    private fun mergeLineBoxes(boxes: List<Box>, imageWidth: Int, imageHeight: Int): List<Box> {
        if (boxes.isEmpty()) return emptyList()
        val sorted = boxes.sortedWith(compareBy<Box> { it.top }.thenBy { it.left })
        val groups = ArrayList<Box>()
        for (box in sorted) {
            var mergedInto: Box? = null
            for (index in groups.indices.reversed()) {
                val group = groups[index]
                if (box.top > group.bottom + max(4, group.height() / 4)) break
                val verticalOverlap = min(box.bottom, group.bottom) - max(box.top, group.top)
                val smallerHeight = max(1, min(box.height(), group.height()))
                val horizontalGap = max(0, max(box.left - group.right, group.left - box.right))
                val closeEnough = horizontalGap <= max(group.height() * 1.7, imageWidth * 0.055)
                val overlaps = verticalOverlap >= smallerHeight * 0.28
                val tinyAttachment = box.height() <= group.height() * 0.45 &&
                    box.bottom >= group.top - 4 &&
                    box.top <= group.bottom + 4 &&
                    horizontalGap <= group.height() * 1.2
                if ((overlaps && closeEnough) || tinyAttachment) {
                    mergedInto = group
                    groups[index] = Box(
                        min(group.left, box.left),
                        min(group.top, box.top),
                        max(group.right, box.right),
                        max(group.bottom, box.bottom),
                        group.columnIndex,
                    )
                    break
                }
            }
            if (mergedInto == null) {
                groups.add(box.copy(columnIndex = 0))
            }
        }
        // Repeat one merge pass to join boxes that became adjacent after earlier merges.
        var changed = true
        var current = groups
        var pass = 0
        while (changed && pass < 4) {
            changed = false
            pass++
            val next = ArrayList<Box>()
            for (box in current.sortedWith(compareBy<Box> { it.top }.thenBy { it.left })) {
                var merged = false
                for (index in next.indices) {
                    val group = next[index]
                    val verticalOverlap = min(box.bottom, group.bottom) - max(box.top, group.top)
                    val smallerHeight = max(1, min(box.height(), group.height()))
                    val horizontalGap = max(0, max(box.left - group.right, group.left - box.right))
                    if (verticalOverlap >= smallerHeight * 0.45 &&
                        horizontalGap <= max(group.height() * 1.3, imageWidth * 0.035)
                    ) {
                        next[index] = Box(
                            min(group.left, box.left),
                            min(group.top, box.top),
                            max(group.right, box.right),
                            max(group.bottom, box.bottom),
                            group.columnIndex,
                        )
                        merged = true
                        changed = true
                        break
                    }
                }
                if (!merged) next.add(box)
            }
            current = next
        }
        return current.filter { box ->
            val width = box.width()
            val height = box.height()
            width >= 8 && height >= 6 &&
                height <= imageHeight * 0.22f &&
                !(height > 4 && width.toFloat() / height.toFloat() < 0.30f)
        }
    }

    private fun orderReadingLines(boxes: List<Box>, imageWidth: Int): List<Box> {
        if (boxes.isEmpty()) return emptyList()
        val center = imageWidth * 0.5f
        val leftPage = boxes.filter { it.centerX() < center && it.right <= imageWidth * 0.60f }
        val rightPage = boxes.filter { it.centerX() >= center && it.left >= imageWidth * 0.40f }
        val twoColumns = leftPage.size >= 2 && rightPage.size >= 2 &&
            leftPage.size + rightPage.size >= boxes.size - 1
        if (twoColumns) {
            val ordered = ArrayList<Box>(boxes.size)
            ordered.addAll(
                leftPage.sortedWith(compareBy<Box> { it.top }.thenBy { it.left })
                    .map { it.copy(columnIndex = 0) },
            )
            ordered.addAll(
                rightPage.sortedWith(compareBy<Box> { it.top }.thenBy { it.left })
                    .map { it.copy(columnIndex = 1) },
            )
            // Include any box crossing the gutter at its vertical position rather than losing it.
            boxes.filter { it.centerX() < center && it !in leftPage }
                .plus(boxes.filter { it.centerX() >= center && it !in rightPage })
                .sortedWith(compareBy<Box> { it.top }.thenBy { it.left })
                .forEach { ordered.add(it.copy(columnIndex = 0)) }
            return ordered.distinctBy { listOf(it.left, it.top, it.right, it.bottom) }
        }
        return boxes.sortedWith(compareBy<Box> { it.top }.thenBy { it.left })
    }

    private fun extractWords(
        cleanMask: Mat,
        box: Box,
        inverseScale: Float,
        imageWidth: Int,
        imageHeight: Int,
    ): List<DetectedWordRegion> {
        if (box.width() <= 2 || box.height() <= 2) return emptyList()
        val left = box.left.coerceIn(0, cleanMask.cols() - 1)
        val top = box.top.coerceIn(0, cleanMask.rows() - 1)
        val right = box.right.coerceIn(left + 1, cleanMask.cols())
        val bottom = box.bottom.coerceIn(top + 1, cleanMask.rows())
        val width = right - left
        if (width <= 2) return emptyList()
        val columnInk = IntArray(width)
        val row = ByteArray(width)
        for (y in top until bottom) {
            cleanMask.get(y, left, row)
            for (x in 0 until width) {
                if ((row[x].toInt() and 0xFF) != 0) columnInk[x]++
            }
        }
        val gapThreshold = max(2, (box.height() * 0.28f).roundToInt())
        val regions = ArrayList<DetectedWordRegion>()
        var x = 0
        while (x < width) {
            while (x < width && columnInk[x] == 0) x++
            if (x >= width) break
            val start = x
            var lastInk = x
            var gap = 0
            x++
            while (x < width) {
                if (columnInk[x] > 0) {
                    lastInk = x
                    gap = 0
                } else {
                    gap++
                    if (gap > gapThreshold) break
                }
                x++
            }
            val segRight = lastInk + 1
            if (segRight - start >= 2) {
                val wordLeft = ((left + start) * inverseScale).roundToInt()
                    .coerceIn(0, imageWidth - 1)
                val wordRight = ((left + segRight) * inverseScale).roundToInt()
                    .coerceIn(wordLeft + 1, imageWidth)
                regions.add(
                    DetectedWordRegion(
                        left = wordLeft,
                        top = (top * inverseScale).roundToInt().coerceIn(0, imageHeight - 1),
                        right = wordRight,
                        bottom = (bottom * inverseScale).roundToInt()
                            .coerceIn(1, imageHeight),
                    ),
                )
            }
        }
        return regions
    }

    private data class Box(
        val left: Int,
        val top: Int,
        val right: Int,
        val bottom: Int,
        val columnIndex: Int = 0,
    ) {
        fun width(): Int = right - left
        fun height(): Int = bottom - top
        fun centerX(): Float = (left + right) / 2f
    }

    companion object {
        private const val DETECTION_MAX_DIMENSION = 1280f
        private const val MIN_IMAGE_SIDE = 24
    }
}
