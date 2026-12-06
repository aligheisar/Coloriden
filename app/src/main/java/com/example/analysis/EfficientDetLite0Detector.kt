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
import kotlin.math.exp
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

private const val DETECTOR_TAG = "EfficientDetLite0"
private const val DETECTOR_ASSET_NAME = "efficientdet_lite0_int8.tflite"
private const val LABELS_ASSET_NAME = "coco_labels.txt"
private const val MODEL_STAGE_VERSION = "effdet0-v2"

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
 * LiteRT CompiledModel wrapper for MediaPipe EfficientDet-Lite0 INT8 (320x320 RGB UINT8 input).
 *
 * Uses the pure built-in operator graph (zero TFLite_Detection_PostProcess custom ops, static
 * [1, 19206, 90] sigmoid scores + [1, 19206, 4] box deltas) so LiteRT CompiledModel executes
 * cleanly with fixed pre-allocated TensorBuffers and decodes + NMS on CPU in ~1-2 ms.
 *
 * Threading & lifecycle contract:
 * - Must be created, invoked, and closed on the SAME single-thread background executor.
 * - Reuses TensorBuffers across frames to avoid per-frame native heap allocations.
 */
class EfficientDetLite0Detector private constructor(
    private val model: CompiledModel,
    private val labels: List<String>,
    val activeAccelerator: Accelerator
) : AutoCloseable {

    private val inputs = mutableListOf<TensorBuffer>()
    private val outputs = mutableListOf<TensorBuffer>()
    private val warmupBuffer = ByteArray(LetterboxPreprocessor.MODEL_INPUT_SIZE * LetterboxPreprocessor.MODEL_INPUT_SIZE * 3)
    private var scoresOutputIdx = 0
    private var boxesOutputIdx = 1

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
            require(inputs.isNotEmpty() && outputs.size >= 2) {
                "Unexpected tensor counts: inputs=${inputs.size}, outputs=${outputs.size}"
            }

            // Warm-up run compiles kernels before the first live frame and identifies output indices
            inputs[0].writeInt8(warmupBuffer)
            model.run(inputs, outputs)

            val out0 = outputs[0].readFloat()
            val out1 = outputs[1].readFloat()
            if (out0.size == ANCHOR_COUNT * NUM_CLASSES && out1.size == ANCHOR_COUNT * 4) {
                scoresOutputIdx = 0
                boxesOutputIdx = 1
            } else if (out1.size == ANCHOR_COUNT * NUM_CLASSES && out0.size == ANCHOR_COUNT * 4) {
                scoresOutputIdx = 1
                boxesOutputIdx = 0
            } else if (out0.size >= out1.size) {
                scoresOutputIdx = 0
                boxesOutputIdx = 1
            } else {
                scoresOutputIdx = 1
                boxesOutputIdx = 0
            }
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

        val scores = outputs[scoresOutputIdx].readFloat()
        val rawBoxes = outputs[boxesOutputIdx].readFloat()

        val decoded = decodeRawOutputs(
            scores = scores,
            rawBoxes = rawBoxes,
            labels = labels,
            rgbBytes = rgbBytes,
            transform = transform,
            scoreThreshold = scoreThreshold,
            maxResults = maxResults
        )

        val elapsed = (SystemClock.elapsedRealtime() - startMs).coerceAtLeast(1L)
        lastInferenceMs = elapsed
        averageInferenceMs = if (averageInferenceMs == 0f) {
            elapsed.toFloat()
        } else {
            averageInferenceMs * 0.8f + elapsed * 0.2f
        }
        return decoded
    }

    override fun close() {
        (inputs + outputs).forEach { runCatching { it.close() } }
        inputs.clear()
        outputs.clear()
        runCatching { model.close() }
    }

    companion object {
        const val ANCHOR_COUNT = 19206
        const val NUM_CLASSES = 90
        private const val NMS_IOU_THRESHOLD = 0.45f
        private const val MAX_PRE_NMS_CANDIDATES = 48

        private val sharedEnvironment: Environment by lazy { Environment.create() }

        /**
         * Precomputed EfficientDet-Lite0 (320x320) SSD anchors in (cy, cx, h, w) format.
         * Feature map grids: [40, 20, 10, 5, 3], anchor_scale=3.0, 3 octave scales, 3 aspect ratios.
         */
        val ssdAnchors: FloatArray by lazy {
            val out = FloatArray(ANCHOR_COUNT * 4)
            var idx = 0
            val grids = intArrayOf(40, 20, 10, 5, 3)
            val octaveScales = doubleArrayOf(1.0, Math.pow(2.0, 1.0 / 3.0), Math.pow(2.0, 2.0 / 3.0))
            val aspectRatios = doubleArrayOf(1.0, 2.0, 0.5)

            for (grid in grids) {
                val baseSize = 3.0 / grid.toDouble()
                for (y in 0 until grid) {
                    val cy = ((y + 0.5) / grid.toDouble()).toFloat()
                    for (x in 0 until grid) {
                        val cx = ((x + 0.5) / grid.toDouble()).toFloat()
                        for (oct in octaveScales) {
                            val sz = baseSize * oct
                            for (ar in aspectRatios) {
                                val sq = sqrt(ar)
                                out[idx++] = cy
                                out[idx++] = cx
                                out[idx++] = (sz / sq).toFloat()
                                out[idx++] = (sz * sq).toFloat()
                            }
                        }
                    }
                }
            }
            out
        }

        private data class CandidateBox(
            val label: String,
            val classIdx: Int,
            val score: Float,
            val ymin: Float,
            val xmin: Float,
            val ymax: Float,
            val xmax: Float
        )

        fun decodeRawOutputs(
            scores: FloatArray,
            rawBoxes: FloatArray,
            labels: List<String>,
            rgbBytes: ByteArray?,
            transform: LetterboxTransform,
            scoreThreshold: Float,
            maxResults: Int,
            iouThreshold: Float = NMS_IOU_THRESHOLD
        ): List<EfficientDetDetection> {
            val anchorLimit = minOf(
                ANCHOR_COUNT,
                scores.size / NUM_CLASSES,
                rawBoxes.size / 4
            )
            if (anchorLimit <= 0) return emptyList()

            val preNms = ArrayList<CandidateBox>(16)
            val anchors = ssdAnchors
            val clampedThreshold = scoreThreshold.coerceIn(0.15f, 0.95f)

            for (a in 0 until anchorLimit) {
                val scoreBase = a * NUM_CLASSES
                var bestScore = clampedThreshold
                var bestClass = -1
                for (c in 0 until NUM_CLASSES) {
                    val s = scores[scoreBase + c]
                    if (s.isFinite() && s >= bestScore) {
                        val lbl = labels.getOrNull(c)
                        if (lbl != null && lbl != "???") {
                            bestScore = s
                            bestClass = c
                        }
                    }
                }
                if (bestClass < 0) continue

                val label = formatCocoLabel(labels[bestClass]) ?: continue
                val bBase = a * 4
                val ay = anchors[bBase]
                val ax = anchors[bBase + 1]
                val ah = anchors[bBase + 2]
                val aw = anchors[bBase + 3]

                val ty = rawBoxes[bBase]
                val tx = rawBoxes[bBase + 1]
                val th = rawBoxes[bBase + 2].coerceIn(-6f, 6f)
                val tw = rawBoxes[bBase + 3].coerceIn(-6f, 6f)

                val yCenter = ty * ah + ay
                val xCenter = tx * aw + ax
                val halfH = 0.5f * exp(th) * ah
                val halfW = 0.5f * exp(tw) * aw

                val ymin = (yCenter - halfH).coerceIn(0f, 1f)
                val xmin = (xCenter - halfW).coerceIn(0f, 1f)
                val ymax = (yCenter + halfH).coerceIn(0f, 1f)
                val xmax = (xCenter + halfW).coerceIn(0f, 1f)
                if (xmax - xmin < 0.03f || ymax - ymin < 0.03f) continue

                preNms += CandidateBox(
                    label = label,
                    classIdx = bestClass,
                    score = bestScore.coerceIn(0f, 1f),
                    ymin = ymin,
                    xmin = xmin,
                    ymax = ymax,
                    xmax = xmax
                )
            }

            if (preNms.isEmpty()) return emptyList()
            preNms.sortByDescending { it.score }

            val topCandidates = if (preNms.size > MAX_PRE_NMS_CANDIDATES) {
                preNms.subList(0, MAX_PRE_NMS_CANDIDATES)
            } else {
                preNms
            }

            val kept = ArrayList<EfficientDetDetection>(maxResults)
            val suppressed = BooleanArray(topCandidates.size)
            val limit = maxResults.coerceIn(1, 5)

            for (i in topCandidates.indices) {
                if (suppressed[i]) continue
                val cand = topCandidates[i]

                val unletterboxed = LetterboxPreprocessor.unletterboxNormalizedRect(
                    ymin = cand.ymin,
                    xmin = cand.xmin,
                    ymax = cand.ymax,
                    xmax = cand.xmax,
                    transform = transform
                )
                if (unletterboxed.width() >= 0.04f && unletterboxed.height() >= 0.04f) {
                    val dominantArgb = if (rgbBytes != null) {
                        LetterboxPreprocessor.sampleColorFromRgbBytes(
                            rgbBytes = rgbBytes,
                            targetSize = transform.targetSize,
                            ymin = cand.ymin,
                            xmin = cand.xmin,
                            ymax = cand.ymax,
                            xmax = cand.xmax
                        )
                    } else {
                        0xFF2B59FF.toInt()
                    }
                    kept += EfficientDetDetection(
                        left = unletterboxed.left,
                        top = unletterboxed.top,
                        right = unletterboxed.right,
                        bottom = unletterboxed.bottom,
                        label = cand.label,
                        confidence = cand.score,
                        dominantArgb = dominantArgb
                    )
                    if (kept.size >= limit) break
                }

                for (j in (i + 1) until topCandidates.size) {
                    if (suppressed[j]) continue
                    val other = topCandidates[j]
                    val iou = LiveObjectTracker.computeIoU(
                        cand.xmin, cand.ymin, cand.xmax, cand.ymax,
                        other.xmin, other.ymin, other.xmax, other.ymax
                    )
                    val sameClassCutoff = if (cand.classIdx == other.classIdx) iouThreshold else 0.72f
                    if (iou >= sameClassCutoff) {
                        suppressed[j] = true
                    }
                }
            }

            return kept
        }

        private fun formatCocoLabel(rawLabel: String): String? {
            val raw = rawLabel.trim()
            if (raw.isEmpty() || raw == "???") return null
            return raw.split(' ')
                .filter { it.isNotEmpty() }
                .joinToString(" ") { part ->
                    part.replaceFirstChar { ch ->
                        if (ch.isLowerCase()) ch.titlecase(Locale.US) else ch.toString()
                    }
                }
        }

        /**
         * Creates an EfficientDet-Lite0 INT8 detector.
         * Starts with CPU INT8 XNNPACK; falls back to plain CPU options if XNNPACK flags fail,
         * and supports optional GPU evaluation with clean CPU fallback.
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
                    Log.i(DETECTOR_TAG, "GPU delegate unsupported for EfficientDet-Lite0, using CPU INT8: ${e.message}")
                } catch (t: Throwable) {
                    Log.w(DETECTOR_TAG, "GPU probe failed, falling back to CPU INT8", t)
                }
            }

            // Try XNNPACK multi-threaded CPU INT8 first (without shared cache file lock)
            try {
                val cpuModel = CompiledModel.create(stagedFile.path, buildXnnpackCpuOptions(), sharedEnvironment)
                return EfficientDetLite0Detector(cpuModel, labels, Accelerator.CPU)
            } catch (t: Throwable) {
                Log.w(DETECTOR_TAG, "XNNPACK CPU options failed, retrying default CPU options: ${t.message}")
            }

            val fallbackOptions = CompiledModel.Options(Accelerator.CPU).apply {
                cpuOptions = CompiledModel.CpuOptions(
                    numThreads = Runtime.getRuntime().availableProcessors().coerceIn(2, 4)
                )
            }
            val fallbackModel = CompiledModel.create(stagedFile.path, fallbackOptions, sharedEnvironment)
            return EfficientDetLite0Detector(fallbackModel, labels, Accelerator.CPU)
        }

        private fun buildXnnpackCpuOptions(): CompiledModel.Options =
            CompiledModel.Options(Accelerator.CPU).apply {
                val threadCount = Runtime.getRuntime().availableProcessors().coerceIn(2, 4)
                cpuOptions = CompiledModel.CpuOptions(
                    numThreads = threadCount,
                    xnnPackFlags = 0x23
                )
            }

        private fun stageModelAsset(context: Context): File =
            File(context.noBackupFilesDir, "$MODEL_STAGE_VERSION-$DETECTOR_ASSET_NAME").also { file ->
                if (!file.isFile || file.length() < 100_000L) {
                    context.noBackupFilesDir.listFiles()?.forEach { old ->
                        if (old.name.endsWith("-$DETECTOR_ASSET_NAME")) {
                            old.delete()
                        }
                    }
                    // Clean up any legacy XNNPACK weight caches for EfficientDet-Lite0
                    context.codeCacheDir.listFiles()?.forEach { oldCache ->
                        if (oldCache.name.startsWith("$DETECTOR_ASSET_NAME-")) {
                            oldCache.delete()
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
