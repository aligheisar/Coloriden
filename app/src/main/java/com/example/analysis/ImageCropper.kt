package com.example.analysis

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.ImageDecoder
import android.graphics.Matrix
import android.net.Uri
import android.os.Build
import androidx.camera.core.ImageProxy
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

object ImageCropper {

    fun imageProxyToUprightBitmap(imageProxy: ImageProxy): Bitmap {
        val raw = imageProxy.toBitmap()
        val rotation = imageProxy.imageInfo.rotationDegrees
        return if (rotation != 0) {
            rotateBitmap(raw, rotation).also {
                if (it !== raw) raw.recycle()
            }
        } else {
            raw
        }
    }

    fun rotateBitmap(bitmap: Bitmap, rotationDegrees: Int): Bitmap {
        if (rotationDegrees % 360 == 0) return bitmap
        val matrix = Matrix().apply { postRotate(rotationDegrees.toFloat()) }
        return Bitmap.createBitmap(bitmap, 0, 0, bitmap.width, bitmap.height, matrix, true)
    }

    /**
     * Crops the exact region visible inside the centered reticle rectangle on a PreviewView
     * configured with FILL_CENTER scaling.
     */
    fun cropCenterRectangleFromPreview(
        source: Bitmap,
        previewWidth: Int,
        previewHeight: Int,
        reticleWidthFraction: Float,
        reticleHeightFraction: Float
    ): Bitmap {
        val srcW = source.width
        val srcH = source.height
        if (previewWidth <= 0 || previewHeight <= 0) {
            return cropCenterNormalized(source, reticleWidthFraction, reticleHeightFraction)
        }

        val scale = max(
            previewWidth.toFloat() / srcW.toFloat(),
            previewHeight.toFloat() / srcH.toFloat()
        )
        val visibleSrcW = previewWidth.toFloat() / scale
        val visibleSrcH = previewHeight.toFloat() / scale

        val cropW = (visibleSrcW * reticleWidthFraction).roundToInt().coerceIn(16, srcW)
        val cropH = (visibleSrcH * reticleHeightFraction).roundToInt().coerceIn(16, srcH)

        val left = ((srcW - cropW) / 2f).roundToInt().coerceIn(0, srcW - cropW)
        val top = ((srcH - cropH) / 2f).roundToInt().coerceIn(0, srcH - cropH)

        return Bitmap.createBitmap(source, left, top, cropW, cropH)
    }

    fun cropCenterNormalized(
        source: Bitmap,
        widthFraction: Float,
        heightFraction: Float
    ): Bitmap {
        val srcW = source.width
        val srcH = source.height
        val cropW = (srcW * widthFraction).roundToInt().coerceIn(16, srcW)
        val cropH = (srcH * heightFraction).roundToInt().coerceIn(16, srcH)
        val left = ((srcW - cropW) / 2f).roundToInt().coerceIn(0, srcW - cropW)
        val top = ((srcH - cropH) / 2f).roundToInt().coerceIn(0, srcH - cropH)
        return Bitmap.createBitmap(source, left, top, cropW, cropH)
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
