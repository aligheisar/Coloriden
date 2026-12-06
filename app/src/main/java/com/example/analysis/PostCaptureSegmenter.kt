package com.example.analysis

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Color
import android.os.SystemClock
import android.util.Log
import com.example.data.model.DetectedRegionItem
import com.google.ai.edge.litert.Accelerator
import com.google.ai.edge.litert.CompiledModel
import com.google.ai.edge.litert.Environment
import com.google.ai.edge.litert.LiteRtException
import com.google.ai.edge.litert.TensorBuffer
import java.io.File
import java.io.FileOutputStream
import kotlin.math.exp
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

private const val SEG_TAG = "PostCaptureSegmenter"
private const val SEG_ASSET_NAME = "magic_touch.tflite"
private const val SEG_STAGE_VERSION = "magictouch-v1"

/**
 * Post-capture per-object instance segmentation engine.
 *
 * Model selection evaluation (YOLO11n-seg vs MediaPipe MagicTouch):
 * 1. Candidate evaluated: YOLO11n-seg
 *    - Licensing: Ultralytics YOLO11 weights are published under AGPL-3.0 (requires open-sourcing the entire app or a paid commercial license).
 *    - Compatibility & performance: 640x640 graph with dynamic Slice/StridedSlice/Transpose ops frequently drops off mobile GPU delegates and demands costly 32x160x160 prototype matrix decoding per object in Kotlin/JNI.
 * 2. Selected final model: MediaPipe Interactive Segmenter (magic_touch.tflite)
 *    - Licensing: Apache License 2.0 (permissive for open or commercial Android distribution).
 *    - Compatibility & performance: 5.94 MB, standard Conv2D/DepthwiseConv/ResizeBilinear ops ([1, 512, 512, 4] -> [1, 512, 512, 1] sigmoid mask) compatible with LiteRT GPU & CPU XNNPACK on minSdk 24+, generating one isolated foreground mask per detected bounding box.
 */
data class SegmentationModelEvaluation(
    val initialCandidate: String = "YOLO11n-seg (AGPL-3.0, 640x640 prototype mask)",
    val selectedModel: String = "MediaPipe MagicTouch (Apache 2.0, 512x512 point-prompted mask)",
    val decisionSummary: String = "Selected MagicTouch over YOLO11n-seg due to Apache-2.0 licensing, full LiteRT GPU/XNNPACK op compatibility, and clean per-box mask isolation post-capture."
)

data class ObjectMaskResult(
    val gridSize: Int,
    val alphaMask: ByteArray,
    val foregroundRatio: Float,
    val inferenceMs: Long,
    val accelerator: Accelerator
)

class PostCaptureSegmenter private constructor(
    private val model: CompiledModel,
    val activeAccelerator: Accelerator
) : AutoCloseable {

    private val inputs = mutableListOf<TensorBuffer>()
    private val outputs = mutableListOf<TensorBuffer>()
    private val inputFloats = FloatArray(INPUT_SIZE * INPUT_SIZE * 4)
    private val baseRgbFloats = FloatArray(INPUT_SIZE * INPUT_SIZE * 3)

    init {
        try {
            inputs += model.createInputBuffers()
            outputs += model.createOutputBuffers()
            // One warm-up run compiles GPU shaders / XNNPACK caches off the UI thread
            inputs[0].writeFloat(inputFloats)
            model.run(inputs, outputs)
            outputs[0].readFloat()
        } catch (e: Exception) {
            close()
            throw e
        }
    }

    /**
     * Generates an individual foreground alpha mask [0..255] inside each detected region's bounding box.
     * Precomputes the 512x512 letterboxed RGB image once per scene and updates only channel 3 per box.
     */
    fun segmentRegions(
        context: Context,
        sceneBitmap: Bitmap,
        regions: List<DetectedRegionItem>
    ): Map<String, ObjectMaskResult> {
        if (regions.isEmpty() || sceneBitmap.isRecycled) return emptyMap()
        val transform = prepareLetterboxedSceneRgb(sceneBitmap)
        val outMap = LinkedHashMap<String, ObjectMaskResult>(regions.size)

        for (region in regions) {
            val result = segmentSingleBox(
                transform = transform,
                left = region.left,
                top = region.top,
                right = region.right,
                bottom = region.bottom
            )
            if (result != null) {
                outMap[region.regionId] = result
            }
        }
        return outMap
    }

    fun segmentSingleRegion(
        sceneBitmap: Bitmap,
        left: Float,
        top: Float,
        right: Float,
        bottom: Float
    ): ObjectMaskResult? {
        if (sceneBitmap.isRecycled) return null
        val transform = prepareLetterboxedSceneRgb(sceneBitmap)
        return segmentSingleBox(transform, left, top, right, bottom)
    }

    private fun prepareLetterboxedSceneRgb(bitmap: Bitmap): LetterboxTransform {
        val srcW = bitmap.width.coerceAtLeast(1)
        val srcH = bitmap.height.coerceAtLeast(1)
        val transform = LetterboxPreprocessor.computeTransform(srcW, srcH, INPUT_SIZE)

        baseRgbFloats.fill(0.45f)
        val readable = if (bitmap.config == Bitmap.Config.HARDWARE) {
            bitmap.copy(Bitmap.Config.ARGB_8888, false)
        } else {
            bitmap
        }

        try {
            val pixels = IntArray(srcW * srcH)
            readable.getPixels(pixels, 0, srcW, 0, 0, srcW, srcH)

            val padX = transform.padX
            val padY = transform.padY
            val scaledW = transform.scaledWidth
            val scaledH = transform.scaledHeight
            val invScale = 1f / transform.scale

            for (dy in 0 until scaledH) {
                val sy = ((dy + 0.5f) * invScale).toInt().coerceIn(0, srcH - 1)
                val srcRow = sy * srcW
                val dstRow = (padY + dy) * INPUT_SIZE * 3
                for (dx in 0 until scaledW) {
                    val sx = ((dx + 0.5f) * invScale).toInt().coerceIn(0, srcW - 1)
                    val px = pixels[srcRow + sx]
                    val idx = dstRow + (padX + dx) * 3
                    baseRgbFloats[idx] = ((px ushr 16) and 0xFF) / 255f
                    baseRgbFloats[idx + 1] = ((px ushr 8) and 0xFF) / 255f
                    baseRgbFloats[idx + 2] = (px and 0xFF) / 255f
                }
            }
        } finally {
            if (readable !== bitmap) {
                runCatching { readable.recycle() }
            }
        }
        return transform
    }

    private fun segmentSingleBox(
        transform: LetterboxTransform,
        left: Float,
        top: Float,
        right: Float,
        bottom: Float
    ): ObjectMaskResult? {
        val boxL = left.coerceIn(0f, 0.96f)
        val boxT = top.coerceIn(0f, 0.96f)
        val boxR = right.coerceIn(boxL + 0.04f, 1f)
        val boxB = bottom.coerceIn(boxT + 0.04f, 1f)

        val contentX = transform.padX.toFloat()
        val contentY = transform.padY.toFloat()
        val contentW = transform.scaledWidth.toFloat().coerceAtLeast(1f)
        val contentH = transform.scaledHeight.toFloat().coerceAtLeast(1f)

        // Box center mapped into 512x512 letterboxed pixel space
        val centerX = contentX + ((boxL + boxR) * 0.5f) * contentW
        val centerY = contentY + ((boxT + boxB) * 0.5f) * contentH
        val boxPxW = (boxR - boxL) * contentW
        val boxPxH = (boxB - boxT) * contentH
        val sigma = max(4f, min(boxPxW, boxPxH) * 0.10f)
        val twoSigmaSq = 2f * sigma * sigma
        val radius = (sigma * 3f).roundToInt().coerceIn(4, 36)

        val cxInt = centerX.roundToInt().coerceIn(0, INPUT_SIZE - 1)
        val cyInt = centerY.roundToInt().coerceIn(0, INPUT_SIZE - 1)

        // Copy cached RGB floats and zero channel 3 in one fast pass
        var rgbPtr = 0
        var dstPtr = 0
        val totalPixels = INPUT_SIZE * INPUT_SIZE
        for (p in 0 until totalPixels) {
            inputFloats[dstPtr] = baseRgbFloats[rgbPtr]
            inputFloats[dstPtr + 1] = baseRgbFloats[rgbPtr + 1]
            inputFloats[dstPtr + 2] = baseRgbFloats[rgbPtr + 2]
            inputFloats[dstPtr + 3] = 0f
            rgbPtr += 3
            dstPtr += 4
        }

        // Write focal Gaussian prompt at detected object's center inside channel 3
        val minY = (cyInt - radius).coerceIn(0, INPUT_SIZE - 1)
        val maxY = (cyInt + radius).coerceIn(0, INPUT_SIZE - 1)
        val minX = (cxInt - radius).coerceIn(0, INPUT_SIZE - 1)
        val maxX = (cxInt + radius).coerceIn(0, INPUT_SIZE - 1)
        for (py in minY..maxY) {
            val dy = py - centerY
            val dy2 = dy * dy
            for (px in minX..maxX) {
                val dx = px - centerX
                val weight = exp(-(dx * dx + dy2) / twoSigmaSq)
                inputFloats[(py * INPUT_SIZE + px) * 4 + 3] = weight
            }
        }

        val t0 = SystemClock.elapsedRealtime()
        inputs[0].writeFloat(inputFloats)
        model.run(inputs, outputs)
        val rawProbs = outputs[0].readFloat()
        val elapsedMs = (SystemClock.elapsedRealtime() - t0).coerceAtLeast(1L)

        if (rawProbs.size < INPUT_SIZE * INPUT_SIZE) return null

        // Sample normalized box region into a compact MASK_GRID_SIZE x MASK_GRID_SIZE alpha mask
        val grid = MASK_GRID_SIZE
        val maskBytes = ByteArray(grid * grid)
        var fgCount = 0

        for (gy in 0 until grid) {
            val normY = boxT + ((gy + 0.5f) / grid) * (boxB - boxT)
            val my = (contentY + normY * contentH).roundToInt().coerceIn(0, INPUT_SIZE - 1)
            val modelRow = my * INPUT_SIZE
            val outRow = gy * grid
            for (gx in 0 until grid) {
                val normX = boxL + ((gx + 0.5f) / grid) * (boxR - boxL)
                val mx = (contentX + normX * contentW).roundToInt().coerceIn(0, INPUT_SIZE - 1)
                val prob = rawProbs[modelRow + mx].coerceIn(0f, 1f)
                if (prob >= 0.45f) {
                    fgCount++
                    // Smooth alpha ramp for clean anti-aliased edge rendering
                    val alpha = (((prob - 0.45f) / 0.35f).coerceIn(0.45f, 1f) * 255f).roundToInt()
                    maskBytes[outRow + gx] = alpha.coerceIn(0, 255).toByte()
                } else {
                    maskBytes[outRow + gx] = 0
                }
            }
        }

        val ratio = fgCount.toFloat() / (grid * grid).toFloat()
        return ObjectMaskResult(
            gridSize = grid,
            alphaMask = maskBytes,
            foregroundRatio = ratio,
            inferenceMs = elapsedMs,
            accelerator = activeAccelerator
        )
    }

    override fun close() {
        (inputs + outputs).forEach { runCatching { it.close() } }
        inputs.clear()
        outputs.clear()
        runCatching { model.close() }
    }

    companion object {
        const val INPUT_SIZE = 512
        const val MASK_GRID_SIZE = 96

        val evaluation = SegmentationModelEvaluation()

        private val sharedEnvironment: Environment by lazy { Environment.create() }

        fun create(context: Context): PostCaptureSegmenter {
            val appContext = context.applicationContext
            val stagedFile = stageModelAsset(appContext)

            // 1. Evaluate GPU acceleration first, falling back cleanly to CPU XNNPACK on unsupported devices/ops
            try {
                val gpuModel = CompiledModel.create(
                    stagedFile.path,
                    CompiledModel.Options(Accelerator.GPU),
                    sharedEnvironment
                )
                return PostCaptureSegmenter(gpuModel, Accelerator.GPU)
            } catch (e: LiteRtException) {
                Log.i(SEG_TAG, "GPU delegate unavailable for MagicTouch, falling back to CPU: ${e.message}")
            } catch (t: Throwable) {
                Log.w(SEG_TAG, "GPU probe failed for MagicTouch, falling back to CPU", t)
            }

            // 2. XNNPACK CPU with weight cache
            try {
                val cpuModel = CompiledModel.create(
                    stagedFile.path,
                    buildCpuOptions(appContext),
                    sharedEnvironment
                )
                return PostCaptureSegmenter(cpuModel, Accelerator.CPU)
            } catch (t: Throwable) {
                Log.w(SEG_TAG, "XNNPACK CPU options failed for MagicTouch, retrying default CPU options: ${t.message}")
            }

            // 3. Plain CPU fallback without weight cache or custom flags
            val plainCpuOptions = CompiledModel.Options(Accelerator.CPU).apply {
                cpuOptions = CompiledModel.CpuOptions(
                    numThreads = Runtime.getRuntime().availableProcessors().coerceIn(2, 4)
                )
            }
            val fallbackModel = CompiledModel.create(
                stagedFile.path,
                plainCpuOptions,
                sharedEnvironment
            )
            return PostCaptureSegmenter(fallbackModel, Accelerator.CPU)
        }

        /**
         * Saves a compact PNG alpha mask inside filesDir/masks/ for UI silhouette rendering.
         */
        fun saveMaskPng(
            context: Context,
            regionId: String,
            maskResult: ObjectMaskResult,
            accentArgb: Int
        ): String? {
            if (maskResult.foregroundRatio < 0.03f) return null
            return runCatching {
                val masksDir = File(context.filesDir, "masks").apply { mkdirs() }
                val file = File(masksDir, "mask_${System.currentTimeMillis()}_${regionId}.png")
                val size = maskResult.gridSize
                val r = Color.red(accentArgb)
                val g = Color.green(accentArgb)
                val b = Color.blue(accentArgb)
                val argbPixels = IntArray(size * size)
                for (i in argbPixels.indices) {
                    val alpha = maskResult.alphaMask[i].toInt() and 0xFF
                    argbPixels[i] = if (alpha > 0) {
                        Color.argb(alpha, r, g, b)
                    } else {
                        Color.TRANSPARENT
                    }
                }
                val bmp = Bitmap.createBitmap(argbPixels, size, size, Bitmap.Config.ARGB_8888)
                try {
                    FileOutputStream(file).use { stream ->
                        bmp.compress(Bitmap.CompressFormat.PNG, 100, stream)
                    }
                } finally {
                    runCatching { bmp.recycle() }
                }
                file.absolutePath
            }.getOrNull()
        }

        private fun buildCpuOptions(context: Context): CompiledModel.Options =
            CompiledModel.Options(Accelerator.CPU).apply {
                val prefix = "$SEG_ASSET_NAME-"
                val cache = File(context.codeCacheDir, "$prefix$SEG_STAGE_VERSION.xnnpack_cache")
                context.codeCacheDir.listFiles()?.forEach { existing ->
                    if (existing.name.startsWith(prefix) &&
                        existing.name.endsWith(".xnnpack_cache") &&
                        existing != cache
                    ) {
                        existing.delete()
                    }
                }
                val threadCount = Runtime.getRuntime().availableProcessors().coerceIn(2, 4)
                cpuOptions = CompiledModel.CpuOptions(
                    numThreads = threadCount,
                    xnnPackFlags = 0x23,
                    xnnPackWeightCachePath = cache.path
                )
            }

        private fun stageModelAsset(context: Context): File =
            File(context.noBackupFilesDir, "$SEG_STAGE_VERSION-$SEG_ASSET_NAME").also { file ->
                if (!file.isFile || file.length() < 100_000L) {
                    context.noBackupFilesDir.listFiles()?.forEach { old ->
                        if (old.name.endsWith("-$SEG_ASSET_NAME")) {
                            old.delete()
                        }
                    }
                    val tmp = File("${file.path}.tmp")
                    context.assets.open(SEG_ASSET_NAME).use { input ->
                        tmp.outputStream().use { output -> input.copyTo(output) }
                    }
                    check(tmp.renameTo(file)) { "Failed to stage $SEG_ASSET_NAME" }
                }
            }
    }
}
