package com.example.analysis

import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.ImageFormat
import android.graphics.PixelFormat
import android.graphics.RectF
import androidx.camera.core.ImageProxy
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

data class LetterboxTransform(
    val sourceWidth: Int,
    val sourceHeight: Int,
    val targetSize: Int,
    val scale: Float,
    val scaledWidth: Int,
    val scaledHeight: Int,
    val padX: Int,
    val padY: Int
)

object LetterboxPreprocessor {

    const val MODEL_INPUT_SIZE = 320
    const val LETTERBOX_PAD_VALUE: Byte = 114.toByte()

    fun computeTransform(
        sourceWidth: Int,
        sourceHeight: Int,
        targetSize: Int = MODEL_INPUT_SIZE
    ): LetterboxTransform {
        val safeW = sourceWidth.coerceAtLeast(1)
        val safeH = sourceHeight.coerceAtLeast(1)
        val scale = min(targetSize.toFloat() / safeW, targetSize.toFloat() / safeH)
        val scaledW = (safeW * scale).roundToInt().coerceIn(1, targetSize)
        val scaledH = (safeH * scale).roundToInt().coerceIn(1, targetSize)
        val padX = ((targetSize - scaledW) / 2f).roundToInt().coerceIn(0, targetSize - scaledW)
        val padY = ((targetSize - scaledH) / 2f).roundToInt().coerceIn(0, targetSize - scaledH)
        return LetterboxTransform(
            sourceWidth = safeW,
            sourceHeight = safeH,
            targetSize = targetSize,
            scale = scale,
            scaledWidth = scaledW,
            scaledHeight = scaledH,
            padX = padX,
            padY = padY
        )
    }

    /**
     * Converts normalized coordinates [ymin, xmin, ymax, xmax] in letterboxed targetSize x targetSize space
     * back into normalized upright source frame coordinates [0..1], preserving true aspect ratio.
     */
    fun unletterboxNormalizedRect(
        ymin: Float,
        xmin: Float,
        ymax: Float,
        xmax: Float,
        transform: LetterboxTransform
    ): RectF {
        val t = transform.targetSize.toFloat().coerceAtLeast(1f)
        val contentLeft = transform.padX / t
        val contentTop = transform.padY / t
        val contentW = (transform.scaledWidth / t).coerceAtLeast(1e-4f)
        val contentH = (transform.scaledHeight / t).coerceAtLeast(1e-4f)

        val normL = ((xmin - contentLeft) / contentW).coerceIn(0f, 1f)
        val normT = ((ymin - contentTop) / contentH).coerceIn(0f, 1f)
        val normR = ((xmax - contentLeft) / contentW).coerceIn(0f, 1f)
        val normB = ((ymax - contentTop) / contentH).coerceIn(0f, 1f)
        return RectF(
            min(normL, normR),
            min(normT, normB),
            max(normL, normR),
            max(normT, normB)
        )
    }

    /**
     * Maps normalized coordinates in an upright source frame (srcWidth x srcHeight)
     * into normalized coordinates of a CameraX PreviewView using ScaleType.FILL_CENTER.
     */
    fun mapFrameToPreviewNorm(
        frameRect: RectF,
        srcWidth: Int,
        srcHeight: Int,
        previewWidth: Int,
        previewHeight: Int,
        isFrontCamera: Boolean = false
    ): RectF {
        val l = if (isFrontCamera) 1f - frameRect.right else frameRect.left
        val r = if (isFrontCamera) 1f - frameRect.left else frameRect.right
        val t = frameRect.top
        val b = frameRect.bottom

        if (previewWidth <= 0 || previewHeight <= 0 || srcWidth <= 0 || srcHeight <= 0) {
            return RectF(
                l.coerceIn(0f, 1f),
                t.coerceIn(0f, 1f),
                r.coerceIn(0f, 1f),
                b.coerceIn(0f, 1f)
            )
        }

        val scale = max(
            previewWidth.toFloat() / srcWidth.toFloat(),
            previewHeight.toFloat() / srcHeight.toFloat()
        )
        val displayedW = srcWidth * scale
        val displayedH = srcHeight * scale
        val offsetX = (displayedW - previewWidth) / 2f
        val offsetY = (displayedH - previewHeight) / 2f

        val outL = ((l * displayedW - offsetX) / previewWidth).coerceIn(0f, 1f)
        val outT = ((t * displayedH - offsetY) / previewHeight).coerceIn(0f, 1f)
        val outR = ((r * displayedW - offsetX) / previewWidth).coerceIn(0f, 1f)
        val outB = ((b * displayedH - offsetY) / previewHeight).coerceIn(0f, 1f)
        return RectF(
            min(outL, outR),
            min(outT, outB),
            max(outL, outR),
            max(outT, outB)
        )
    }

    /**
     * Single-pass, zero-Bitmap-allocation conversion from CameraX ImageProxy (YUV_420_888 or RGBA_8888)
     * directly into a reusable letterboxed [targetSize x targetSize x 3] RGB byte buffer.
     * Handles sensor rotation (0, 90, 180, 270) without stretching or rotating intermediate Bitmaps.
     */
    fun fillLetterboxedRgbFromImageProxy(
        imageProxy: ImageProxy,
        outRgbBytes: ByteArray,
        targetSize: Int = MODEL_INPUT_SIZE
    ): LetterboxTransform {
        val rawW = imageProxy.width.coerceAtLeast(1)
        val rawH = imageProxy.height.coerceAtLeast(1)
        val rotation = ((imageProxy.imageInfo.rotationDegrees % 360) + 360) % 360
        val uprightW = if (rotation == 90 || rotation == 270) rawH else rawW
        val uprightH = if (rotation == 90 || rotation == 270) rawW else rawH
        val transform = computeTransform(uprightW, uprightH, targetSize)

        outRgbBytes.fill(LETTERBOX_PAD_VALUE)

        if (imageProxy.format == ImageFormat.YUV_420_888 && imageProxy.planes.size >= 3) {
            fillFromYuvPlanes(
                imageProxy = imageProxy,
                rawW = rawW,
                rawH = rawH,
                rotation = rotation,
                transform = transform,
                outRgbBytes = outRgbBytes
            )
            return transform
        }

        if (imageProxy.format == PixelFormat.RGBA_8888 && imageProxy.planes.isNotEmpty()) {
            fillFromRgbaPlane(
                imageProxy = imageProxy,
                rawW = rawW,
                rawH = rawH,
                rotation = rotation,
                transform = transform,
                outRgbBytes = outRgbBytes
            )
            return transform
        }

        // Fallback for unusual formats (e.g., JPEG)
        val rawBmp = imageProxy.toBitmap()
        val uprightBmp = if (rotation != 0) {
            ImageCropper.rotateBitmap(rawBmp, rotation).also {
                if (it !== rawBmp) runCatching { rawBmp.recycle() }
            }
        } else {
            rawBmp
        }
        return try {
            letterboxBitmapToRgbBytes(uprightBmp, outRgbBytes, targetSize)
        } finally {
            runCatching { if (!uprightBmp.isRecycled) uprightBmp.recycle() }
        }
    }

    private fun fillFromYuvPlanes(
        imageProxy: ImageProxy,
        rawW: Int,
        rawH: Int,
        rotation: Int,
        transform: LetterboxTransform,
        outRgbBytes: ByteArray
    ) {
        val yPlane = imageProxy.planes[0]
        val uPlane = imageProxy.planes[1]
        val vPlane = imageProxy.planes[2]

        val yBuf = yPlane.buffer
        val uBuf = uPlane.buffer
        val vBuf = vPlane.buffer

        val yRowStride = yPlane.rowStride
        val yPixelStride = yPlane.pixelStride
        val uvRowStride = uPlane.rowStride
        val uvPixelStride = uPlane.pixelStride
        val vRowStride = vPlane.rowStride
        val vPixelStride = vPlane.pixelStride

        val yLimit = yBuf.limit()
        val uLimit = uBuf.limit()
        val vLimit = vBuf.limit()

        val target = transform.targetSize
        val padX = transform.padX
        val padY = transform.padY
        val scaledW = transform.scaledWidth
        val scaledH = transform.scaledHeight
        val invScale = 1f / transform.scale
        val uprightW = transform.sourceWidth
        val uprightH = transform.sourceHeight

        for (dy in 0 until scaledH) {
            val outY = padY + dy
            val uy = ((dy + 0.5f) * invScale).toInt().coerceIn(0, uprightH - 1)
            val rowOffset = outY * target * 3

            for (dx in 0 until scaledW) {
                val ux = ((dx + 0.5f) * invScale).toInt().coerceIn(0, uprightW - 1)

                val srcX: Int
                val srcY: Int
                when (rotation) {
                    90 -> {
                        srcX = uy
                        srcY = rawH - 1 - ux
                    }
                    180 -> {
                        srcX = rawW - 1 - ux
                        srcY = rawH - 1 - uy
                    }
                    270 -> {
                        srcX = rawW - 1 - uy
                        srcY = ux
                    }
                    else -> {
                        srcX = ux
                        srcY = uy
                    }
                }

                val sx = srcX.coerceIn(0, rawW - 1)
                val sy = srcY.coerceIn(0, rawH - 1)
                val yIdx = (sy * yRowStride + sx * yPixelStride).coerceIn(0, yLimit - 1)
                val uvX = sx ushr 1
                val uvY = sy ushr 1
                val uIdx = (uvY * uvRowStride + uvX * uvPixelStride).coerceIn(0, uLimit - 1)
                val vIdx = (uvY * vRowStride + uvX * vPixelStride).coerceIn(0, vLimit - 1)

                val yVal = (yBuf.get(yIdx).toInt() and 0xFF)
                val uVal = (uBuf.get(uIdx).toInt() and 0xFF) - 128
                val vVal = (vBuf.get(vIdx).toInt() and 0xFF) - 128

                // Fast integer BT.601 YUV -> RGB
                val r = (yVal + ((1436 * vVal) shr 10)).coerceIn(0, 255)
                val g = (yVal - ((352 * uVal + 731 * vVal) shr 10)).coerceIn(0, 255)
                val b = (yVal + ((1815 * uVal) shr 10)).coerceIn(0, 255)

                val outIdx = rowOffset + (padX + dx) * 3
                outRgbBytes[outIdx] = r.toByte()
                outRgbBytes[outIdx + 1] = g.toByte()
                outRgbBytes[outIdx + 2] = b.toByte()
            }
        }
    }

    private fun fillFromRgbaPlane(
        imageProxy: ImageProxy,
        rawW: Int,
        rawH: Int,
        rotation: Int,
        transform: LetterboxTransform,
        outRgbBytes: ByteArray
    ) {
        val plane = imageProxy.planes[0]
        val buf = plane.buffer
        val rowStride = plane.rowStride
        val pixelStride = plane.pixelStride.coerceAtLeast(4)
        val limit = buf.limit()

        val target = transform.targetSize
        val padX = transform.padX
        val padY = transform.padY
        val scaledW = transform.scaledWidth
        val scaledH = transform.scaledHeight
        val invScale = 1f / transform.scale
        val uprightW = transform.sourceWidth
        val uprightH = transform.sourceHeight

        for (dy in 0 until scaledH) {
            val outY = padY + dy
            val uy = ((dy + 0.5f) * invScale).toInt().coerceIn(0, uprightH - 1)
            val rowOffset = outY * target * 3

            for (dx in 0 until scaledW) {
                val ux = ((dx + 0.5f) * invScale).toInt().coerceIn(0, uprightW - 1)
                val srcX: Int
                val srcY: Int
                when (rotation) {
                    90 -> {
                        srcX = uy
                        srcY = rawH - 1 - ux
                    }
                    180 -> {
                        srcX = rawW - 1 - ux
                        srcY = rawH - 1 - uy
                    }
                    270 -> {
                        srcX = rawW - 1 - uy
                        srcY = ux
                    }
                    else -> {
                        srcX = ux
                        srcY = uy
                    }
                }
                val sx = srcX.coerceIn(0, rawW - 1)
                val sy = srcY.coerceIn(0, rawH - 1)
                val idx = (sy * rowStride + sx * pixelStride).coerceIn(0, limit - 4)
                val outIdx = rowOffset + (padX + dx) * 3
                outRgbBytes[outIdx] = buf.get(idx)
                outRgbBytes[outIdx + 1] = buf.get(idx + 1)
                outRgbBytes[outIdx + 2] = buf.get(idx + 2)
            }
        }
    }

    /**
     * Aspect-ratio-preserving letterbox from an upright Bitmap into [targetSize x targetSize x 3] RGB bytes.
     */
    fun letterboxBitmapToRgbBytes(
        bitmap: Bitmap,
        outRgbBytes: ByteArray,
        targetSize: Int = MODEL_INPUT_SIZE,
        reusablePixels: IntArray? = null
    ): LetterboxTransform {
        val srcW = bitmap.width.coerceAtLeast(1)
        val srcH = bitmap.height.coerceAtLeast(1)
        val transform = computeTransform(srcW, srcH, targetSize)

        outRgbBytes.fill(LETTERBOX_PAD_VALUE)

        val readable = if (bitmap.config == Bitmap.Config.HARDWARE) {
            bitmap.copy(Bitmap.Config.ARGB_8888, false)
        } else {
            bitmap
        }

        try {
            val pixels = if (reusablePixels != null && reusablePixels.size >= srcW * srcH) {
                reusablePixels
            } else {
                IntArray(srcW * srcH)
            }
            readable.getPixels(pixels, 0, srcW, 0, 0, srcW, srcH)

            val padX = transform.padX
            val padY = transform.padY
            val scaledW = transform.scaledWidth
            val scaledH = transform.scaledHeight
            val invScale = 1f / transform.scale

            for (dy in 0 until scaledH) {
                val srcY = ((dy + 0.5f) * invScale).toInt().coerceIn(0, srcH - 1)
                val srcRow = srcY * srcW
                val outRow = (padY + dy) * targetSize * 3
                for (dx in 0 until scaledW) {
                    val srcX = ((dx + 0.5f) * invScale).toInt().coerceIn(0, srcW - 1)
                    val px = pixels[srcRow + srcX]
                    val outIdx = outRow + (padX + dx) * 3
                    outRgbBytes[outIdx] = ((px ushr 16) and 0xFF).toByte()
                    outRgbBytes[outIdx + 1] = ((px ushr 8) and 0xFF).toByte()
                    outRgbBytes[outIdx + 2] = (px and 0xFF).toByte()
                }
            }
            return transform
        } finally {
            if (readable !== bitmap) {
                runCatching { readable.recycle() }
            }
        }
    }

    /**
     * Samples average dominant color directly inside normalized [ymin..ymax, xmin..xmax] of the 320x320 RGB buffer.
     * Avoids allocating any Bitmap or calling Bitmap.getPixel per frame.
     */
    fun sampleColorFromRgbBytes(
        rgbBytes: ByteArray,
        targetSize: Int,
        ymin: Float,
        xmin: Float,
        ymax: Float,
        xmax: Float
    ): Int {
        val x1 = (xmin.coerceIn(0f, 1f) * (targetSize - 1)).roundToInt()
        val y1 = (ymin.coerceIn(0f, 1f) * (targetSize - 1)).roundToInt()
        val x2 = (xmax.coerceIn(0f, 1f) * (targetSize - 1)).roundToInt().coerceAtLeast(x1)
        val y2 = (ymax.coerceIn(0f, 1f) * (targetSize - 1)).roundToInt().coerceAtLeast(y1)

        val cx = (x1 + x2) / 2
        val cy = (y1 + y2) / 2
        val dx = ((x2 - x1) * 0.22f).roundToInt()
        val dy = ((y2 - y1) * 0.22f).roundToInt()

        val sampleCoords = arrayOf(
            cx to cy,
            (cx - dx).coerceIn(0, targetSize - 1) to (cy - dy).coerceIn(0, targetSize - 1),
            (cx + dx).coerceIn(0, targetSize - 1) to (cy - dy).coerceIn(0, targetSize - 1),
            (cx - dx).coerceIn(0, targetSize - 1) to (cy + dy).coerceIn(0, targetSize - 1),
            (cx + dx).coerceIn(0, targetSize - 1) to (cy + dy).coerceIn(0, targetSize - 1)
        )

        var rSum = 0
        var gSum = 0
        var bSum = 0
        for ((px, py) in sampleCoords) {
            val idx = (py * targetSize + px) * 3
            if (idx + 2 < rgbBytes.size) {
                rSum += rgbBytes[idx].toInt() and 0xFF
                gSum += rgbBytes[idx + 1].toInt() and 0xFF
                bSum += rgbBytes[idx + 2].toInt() and 0xFF
            }
        }
        val n = sampleCoords.size
        return Color.rgb(rSum / n, gSum / n, bSum / n)
    }
}
