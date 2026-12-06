package com.example.analysis

import android.content.Context
import android.os.SystemClock
import android.util.Log
import com.google.ai.edge.litert.Accelerator
import com.google.ai.edge.litert.CompiledModel
import com.google.ai.edge.litert.Environment
import com.google.ai.edge.litert.LiteRtException
import com.google.ai.edge.litert.TensorBuffer
import java.io.File
import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToInt

private const val DETECTOR_TAG = "EfficientDetLite0"
private const val DETECTOR_ASSET_NAME = "efficientdet_lite0_int8.tflite"
private const val LABELS_ASSET_NAME = "coco_labels.txt"
private const val MODEL_STAGE_VERSION = "effdet0-v1"
private const val MAX_DETECTION_SLOTS = 25

data class EfficientDetDetection(
    val left: Float,
    val top: Float,
    val right: Float,
    val bottom: Float,
    val label: String,
    val confidence: Float,
    val dominantArgb: Int
)

/**
 * LiteRT CompiledModel wrapper for EfficientDet-Lite0 INT8 (320x320 RGB UINT8 input).
 *
 * Threading & lifecycle contract:
 * - Must be created, invoked, and closed on the SAME single-thread background executor.
 * - Reuses TensorBuffers and the 320x320 RGB ByteArray across frames to avoid per-frame allocations.
 * - Starts with CPU INT8 (XNNPACK 4 threads + transient indirection buffer 0x23); supports safe GPU evaluation with CPU fallback.
 */
class EfficientDetLite0Detector private constructor(
    private val model: CompiledModel,
    private val labels: List<String>,
    val activeAccelerator: Accelerator
) : AutoCloseable {

    private val inputs = mutableListOf<TensorBuffer>()
    private val outputs = mutableListOf<TensorBuffer>()
    private val warmupBuffer = ByteArray(LetterboxPreprocessor.MODEL_INPUT_SIZE * LetterboxPreprocessor.MODEL_INPUT_SIZE * 3)

    @Volatile
    var lastInferenceMs: Long = 0L
        private set

    @Volatile
    var averageInferenceMs: Float = 0f
        private set

    init {
        try {
            inputs += model.createInputBuffers()
            outputs += model.createOutputBuffers()
            // Warm-up run compiles kernels / caches weights before the first live frame
            inputs[0].writeInt8(warmupBuffer)
            model.run(inputs, outputs)
        } catch (e: Exception) {
            close()
            throw e
        }
    }

    /**
     * Runs detection on a pre-filled 320x320x3 RGB ByteArray (aspect-ratio-preserving letterboxed).
     * Returns detections mapped back to upright source frame normalized coordinates [0..1].
     */
    fun detectFromLetterboxedRgb(
        rgbBytes: ByteArray,
        transform: LetterboxTransform,
        scoreThreshold: Float,
        maxResults: Int
    ): List<EfficientDetDetection> {
        val startMs = SystemClock.elapsedRealtime()
        inputs[0].writeInt8(rgbBytes)
        model.run(inputs, outputs)

        val readArrays = outputs.map { it.readFloat() }
        val elapsed = (SystemClock.elapsedRealtime() - startMs).coerceAtLeast(1L)
        lastInferenceMs = elapsed
        averageInferenceMs = if (averageInferenceMs == 0f) {
            elapsed.toFloat()
        } else {
            averageInferenceMs * 0.8f + elapsed * 0.2f
        }

        val parsed = parsePostProcessedOutputs(readArrays) ?: return emptyList()
        val results = mutableListOf<EfficientDetDetection>()

        val validCount = parsed.count.coerceIn(0, parsed.scores.size)
        for (i in 0 until validCount) {
            val score = parsed.scores[i]
            if (!score.isFinite() || score < scoreThreshold) continue

            val classIdx = parsed.classes[i].roundToInt()
            val label = formatCocoLabel(classIdx) ?: continue

            val base = i * 4
            if (base + 3 >= parsed.boxes.size) break
            val ymin = parsed.boxes[base].coerceIn(0f, 1f)
            val xmin = parsed.boxes[base + 1].coerceIn(0f, 1f)
            val ymax = parsed.boxes[base + 2].coerceIn(0f, 1f)
            val xmax = parsed.boxes[base + 3].coerceIn(0f, 1f)
            if (xmax - xmin < 0.03f || ymax - ymin < 0.03f) continue

            val unletterboxed = LetterboxPreprocessor.unletterboxNormalizedRect(
                ymin = ymin,
                xmin = xmin,
                ymax = ymax,
                xmax = xmax,
                transform = transform
            )
            if (unletterboxed.width() < 0.04f || unletterboxed.height() < 0.04f) continue

            val dominantArgb = LetterboxPreprocessor.sampleColorFromRgbBytes(
                rgbBytes = rgbBytes,
                targetSize = transform.targetSize,
                ymin = ymin,
                xmin = xmin,
                ymax = ymax,
                xmax = xmax
            )

            results += EfficientDetDetection(
                left = unletterboxed.left,
                top = unletterboxed.top,
                right = unletterboxed.right,
                bottom = unletterboxed.bottom,
                label = label,
                confidence = score.coerceIn(0f, 1f),
                dominantArgb = dominantArgb
            )
        }

        return results
            .sortedByDescending { it.confidence }
            .take(maxResults.coerceIn(1, 5))
    }

    private fun formatCocoLabel(classIndex: Int): String? {
        val raw = labels.getOrNull(classIndex)?.trim() ?: return null
        if (raw.isEmpty() || raw == "???") return null
        return raw.split(' ')
            .filter { it.isNotEmpty() }
            .joinToString(" ") { part ->
                part.replaceFirstChar { ch ->
                    if (ch.isLowerCase()) ch.titlecase(Locale.US) else ch.toString()
                }
            }
    }

    private data class ParsedPostProcess(
        val boxes: FloatArray,
        val classes: FloatArray,
        val scores: FloatArray,
        val count: Int
    )

    private fun parsePostProcessedOutputs(arrays: List<FloatArray>): ParsedPostProcess? {
        if (arrays.size < 4) return null
        val boxes = arrays.firstOrNull { it.size >= MAX_DETECTION_SLOTS * 4 }
            ?: arrays.maxByOrNull { it.size }
            ?: return null
        val countArr = arrays.firstOrNull { it.size == 1 }
            ?: arrays.minByOrNull { it.size }
            ?: return null

        val vectorCandidates = arrays.filter { it !== boxes && it !== countArr }
        if (vectorCandidates.size < 2) return null

        val first = vectorCandidates[0]
        val second = vectorCandidates[1]

        // Standard TFLite_Detection_PostProcess order is [boxes, classes, scores, count]
        val firstLooksLikeClasses = first.take(8).all { !it.isFinite() || abs(it - it.roundToInt()) < 1e-3f }
        val secondHasFractionalScores = second.take(8).any { it in 0.001f..0.999f && abs(it - it.roundToInt()) > 1e-3f }

        val (classes, scores) = if (firstLooksLikeClasses || secondHasFractionalScores) {
            first to second
        } else {
            second to first
        }

        val count = if (countArr.isNotEmpty() && countArr[0].isFinite()) {
            countArr[0].roundToInt().coerceIn(0, scores.size)
        } else {
            scores.size
        }

        return ParsedPostProcess(
            boxes = boxes,
            classes = classes,
            scores = scores,
            count = count
        )
    }

    override fun close() {
        (inputs + outputs).forEach { runCatching { it.close() } }
        inputs.clear()
        outputs.clear()
        runCatching { model.close() }
    }

    companion object {
        private val sharedEnvironment: Environment by lazy { Environment.create() }

        /**
         * Creates an EfficientDet-Lite0 INT8 detector.
         * Starts with CPU INT8 XNNPACK by default; if [evaluateGpu] is true, attempts GPU first and falls back to CPU INT8 cleanly.
         */
        fun create(
            context: Context,
            evaluateGpu: Boolean = false
        ): EfficientDetLite0Detector {
            val appContext = context.applicationContext
            val stagedFile = stageModelAsset(appContext)
            val labels = loadLabels(appContext)

            if (evaluateGpu) {
                try {
                    val gpuOptions = CompiledModel.Options(Accelerator.GPU)
                    val gpuModel = CompiledModel.create(stagedFile.path, gpuOptions, sharedEnvironment)
                    return EfficientDetLite0Detector(gpuModel, labels, Accelerator.GPU)
                } catch (e: LiteRtException) {
                    Log.i(DETECTOR_TAG, "GPU delegate unsupported for INT8 EfficientDet-Lite0, using CPU INT8: ${e.message}")
                } catch (t: Throwable) {
                    Log.w(DETECTOR_TAG, "GPU probe failed, falling back to CPU INT8", t)
                }
            }

            val cpuOptions = buildCpuOptions(appContext)
            val cpuModel = CompiledModel.create(stagedFile.path, cpuOptions, sharedEnvironment)
            return EfficientDetLite0Detector(cpuModel, labels, Accelerator.CPU)
        }

        private fun buildCpuOptions(context: Context): CompiledModel.Options =
            CompiledModel.Options(Accelerator.CPU).apply {
                val prefix = "$DETECTOR_ASSET_NAME-"
                val cache = File(context.codeCacheDir, "$prefix$MODEL_STAGE_VERSION.xnnpack_cache")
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
            File(context.noBackupFilesDir, "$MODEL_STAGE_VERSION-$DETECTOR_ASSET_NAME").also { file ->
                if (!file.isFile) {
                    context.noBackupFilesDir.listFiles()?.forEach { old ->
                        if (old.name.endsWith("-$DETECTOR_ASSET_NAME")) {
                            old.delete()
                        }
                    }
                    val tmp = File("${file.path}.tmp")
                    context.assets.open(DETECTOR_ASSET_NAME).use { input ->
                        tmp.outputStream().use { output -> input.copyTo(output) }
                    }
                    check(tmp.renameTo(file)) { "Failed to stage $DETECTOR_ASSET_NAME" }
                }
            }

        private fun loadLabels(context: Context): List<String> =
            context.assets.open(LABELS_ASSET_NAME).bufferedReader().use { reader ->
                reader.readLines()
            }
    }
}
