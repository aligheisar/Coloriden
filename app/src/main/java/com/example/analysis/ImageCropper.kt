package com.example.analysis

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.ImageDecoder
import android.graphics.ImageFormat
import android.graphics.Matrix
import android.net.Uri
import android.os.Build
import androidx.camera.core.ImageProxy
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

object ImageCropper {

    fun imageProxyToUprightBitmap(imageProxy: ImageProxy, maxDimension: Int = 1280): Bitmap {
        val rotation = imageProxy.imageInfo.rotationDegrees
        val raw = if (imageProxy.format == ImageFormat.JPEG && imageProxy.planes.isNotEmpty()) {
            decodeSampledJpegProxy(imageProxy, maxDimension)
        } else {
            imageProxy.toBitmap()
        }
        val upright = if (rotation != 0) {
            rotateBitmap(raw, rotation).also {
                if (it !== raw) runCatching { raw.recycle() }
            }
        } else {
            raw
        }
        return scaleDownMax(upright, maxDimension).also {
            if (it !== upright) runCatching { upright.recycle() }
        }
    }

    private fun decodeSampledJpegProxy(imageProxy: ImageProxy, maxDimension: Int): Bitmap {
        val buffer = imageProxy.planes[0].buffer
        buffer.rewind()
        val bytes = ByteArray(buffer.remaining())
        buffer.get(bytes)

        val boundsOpts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, boundsOpts)
        val longest = max(boundsOpts.outWidth, boundsOpts.outHeight)
        var sampleSize = 1
        while (longest / sampleSize > maxDimension * 2) {
            sampleSize *= 2
        }
        val decodeOpts = BitmapFactory.Options().apply {
            inSampleSize = min(sampleSize, 16)
            inPreferredConfig = Bitmap.Config.ARGB_8888
        }
        return BitmapFactory.decodeByteArray(bytes, 0, bytes.size, decodeOpts)
            ?: imageProxy.toBitmap()
    }

    fun rotateBitmap(bitmap: Bitmap, rotationDegrees: Int): Bitmap {
        if (rotationDegrees % 360 == 0 || bitmap.isRecycled) return bitmap
        val matrix = Matrix().apply { postRotate(rotationDegrees.toFloat()) }
        return Bitmap.createBitmap(bitmap, 0, 0, bitmap.width, bitmap.height, matrix, true)
    }

    /**
     * Crops an upright camera frame to match the exact aspect ratio visible in PreviewView (FILL_CENTER),
     * ensuring saved scene images align 1:1 with live viewfinder object detection rectangles.
     */
    fun cropVisiblePreviewBitmap(
        source: Bitmap,
        previewWidth: Int,
        previewHeight: Int
    ): Bitmap {
        val srcW = source.width
        val srcH = source.height
        if (previewWidth <= 0 || previewHeight <= 0) return source

        val scale = max(
            previewWidth.toFloat() / srcW.toFloat(),
            previewHeight.toFloat() / srcH.toFloat()
        )
        val visibleW = (previewWidth.toFloat() / scale).roundToInt().coerceIn(16, srcW)
        val visibleH = (previewHeight.toFloat() / scale).roundToInt().coerceIn(16, srcH)
        val left = ((srcW - visibleW) / 2f).roundToInt().coerceIn(0, srcW - visibleW)
        val top = ((srcH - visibleH) / 2f).roundToInt().coerceIn(0, srcH - visibleH)

        return if (left == 0 && top == 0 && visibleW == srcW && visibleH == srcH) {
            source
        } else {
            Bitmap.createBitmap(source, left, top, visibleW, visibleH)
        }
    }

    fun cropNormalizedRect(
        source: Bitmap,
        left: Float,
        top: Float,
        right: Float,
        bottom: Float
    ): Bitmap {
        val srcW = source.width.coerceAtLeast(1)
        val srcH = source.height.coerceAtLeast(1)
        val l = (left.coerceIn(0f, 0.95f) * srcW).roundToInt().coerceIn(0, srcW - 2)
        val t = (top.coerceIn(0f, 0.95f) * srcH).roundToInt().coerceIn(0, srcH - 2)
        val r = (right.coerceIn(0.05f, 1f) * srcW).roundToInt().coerceIn(l + 2, srcW)
        val b = (bottom.coerceIn(0.05f, 1f) * srcH).roundToInt().coerceIn(t + 2, srcH)
        return Bitmap.createBitmap(source, l, t, r - l, b - t)
    }

    fun cropCenterNormalized(
        source: Bitmap,
        widthFraction: Float,
        heightFraction: Float
    ): Bitmap {
        val halfW = widthFraction / 2f
        val halfH = heightFraction / 2f
        return cropNormalizedRect(
            source = source,
            left = 0.5f - halfW,
            top = 0.5f - halfH,
            right = 0.5f + halfW,
            bottom = 0.5f + halfH
        )
    }

    fun scaleDownMax(bitmap: Bitmap, maxDimension: Int = 1280): Bitmap {
        val w = bitmap.width.coerceAtLeast(1)
        val h = bitmap.height.coerceAtLeast(1)
        val longest = max(w, h)
        if (longest <= maxDimension) return bitmap
        val ratio = maxDimension.toFloat() / longest.toFloat()
        return Bitmap.createScaledBitmap(
            bitmap,
            (w * ratio).roundToInt().coerceAtLeast(1),
            (h * ratio).roundToInt().coerceAtLeast(1),
            true
        )
    }

    fun decodeBitmapFromUri(context: Context, uri: Uri, maxDimension: Int = 1280): Bitmap? {
        return runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                val source = ImageDecoder.createSource(context.contentResolver, uri)
                ImageDecoder.decodeBitmap(source) { decoder, info, _ ->
                    decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
                    val w = info.size.width
                    val h = info.size.height
                    val longest = max(w, h)
                    if (longest > maxDimension) {
                        val ratio = maxDimension.toFloat() / longest.toFloat()
                        decoder.setTargetSize(
                            (w * ratio).roundToInt().coerceAtLeast(1),
                            (h * ratio).roundToInt().coerceAtLeast(1)
                        )
                    }
                }
            } else {
                val boundsOpts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                context.contentResolver.openInputStream(uri)?.use { stream ->
                    BitmapFactory.decodeStream(stream, null, boundsOpts)
                }
                val longest = max(boundsOpts.outWidth, boundsOpts.outHeight)
                var sampleSize = 1
                while (longest / sampleSize > maxDimension) {
                    sampleSize *= 2
                }
                val decodeOpts = BitmapFactory.Options().apply {
                    inSampleSize = min(sampleSize, 16)
                    inPreferredConfig = Bitmap.Config.ARGB_8888
                }
                context.contentResolver.openInputStream(uri)?.use { stream ->
                    BitmapFactory.decodeStream(stream, null, decodeOpts)
                }
            }
        }.getOrNull()
    }
}
