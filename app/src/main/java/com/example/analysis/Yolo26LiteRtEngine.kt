package com.example.analysis

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Rect
import org.tensorflow.lite.Interpreter
import java.io.FileInputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.MappedByteBuffer
import java.nio.channels.FileChannel
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

private const val YOLO_INPUT_SIZE = 640

internal data class LetterboxTransform(
    val sourceWidth: Int,
    val sourceHeight: Int,
    val resizedWidth: Int,
    val resizedHeight: Int,
    val padLeft: Int,
    val padTop: Int
) {
    val scaleX = resizedWidth.toFloat() / sourceWidth
    val scaleY = resizedHeight.toFloat() / sourceHeight

    fun sourceX(modelX: Float): Float =
        ((modelX - padLeft) / scaleX).coerceIn(0f, sourceWidth.toFloat())

    fun sourceY(modelY: Float): Float =
        ((modelY - padTop) / scaleY).coerceIn(0f, sourceHeight.toFloat())

    companion object {
        fun create(sourceWidth: Int, sourceHeight: Int): LetterboxTransform {
            require(sourceWidth > 0 && sourceHeight > 0)
            val scale = min(YOLO_INPUT_SIZE.toFloat() / sourceWidth, YOLO_INPUT_SIZE.toFloat() / sourceHeight)
            val resizedWidth = (sourceWidth * scale).roundToInt().coerceIn(1, YOLO_INPUT_SIZE)
            val resizedHeight = (sourceHeight * scale).roundToInt().coerceIn(1, YOLO_INPUT_SIZE)
            return LetterboxTransform(
                sourceWidth,
                sourceHeight,
                resizedWidth,
                resizedHeight,
                (YOLO_INPUT_SIZE - resizedWidth) / 2,
                (YOLO_INPUT_SIZE - resizedHeight) / 2
            )
        }
    }
}

internal data class YoloPrediction(
    val classId: Int,
    val label: String,
    val confidence: Float,
    val left: Float,
    val top: Float,
    val right: Float,
    val bottom: Float,
    val mask: ByteArray? = null
)

internal class Yolo26LiteRtEngine(context: Context) : AutoCloseable {
    private val appContext = context.applicationContext
    private val labels = listOf(
        "person", "bicycle", "car", "motorcycle", "airplane", "bus", "train", "truck", "boat", "traffic light",
        "fire hydrant", "stop sign", "parking meter", "bench", "bird", "cat", "dog", "horse", "sheep", "cow",
        "elephant", "bear", "zebra", "giraffe", "backpack", "umbrella", "handbag", "tie", "suitcase", "frisbee",
        "skis", "snowboard", "sports ball", "kite", "baseball bat", "baseball glove", "skateboard", "surfboard",
        "tennis racket", "bottle", "wine glass", "cup", "fork", "knife", "spoon", "bowl", "banana", "apple",
        "sandwich", "orange", "broccoli", "carrot", "hot dog", "pizza", "donut", "cake", "chair", "couch",
        "potted plant", "bed", "dining table", "toilet", "tv", "laptop", "mouse", "remote", "keyboard",
        "cell phone", "microwave", "oven", "toaster", "sink", "refrigerator", "book", "clock", "vase",
        "scissors", "teddy bear", "hair drier", "toothbrush"
    )
    private var detector: YoloModel? = null
    private var segmenter: YoloModel? = null

    @Synchronized
    fun detect(bitmap: Bitmap, threshold: Float, maxObjects: Int): List<YoloPrediction> {
        if (bitmap.isRecycled || bitmap.width < 4 || bitmap.height < 4) return emptyList()
        val model = detector ?: YoloModel(appContext, "yolo26n_w8a32.tflite", includeMasks = false)
            .also { detector = it }
        return model.predict(bitmap, threshold, maxObjects)
    }

    @Synchronized
    fun segment(bitmap: Bitmap, threshold: Float, maxObjects: Int): List<YoloPrediction> {
        if (bitmap.isRecycled || bitmap.width < 4 || bitmap.height < 4) return emptyList()
        val model = segmenter ?: YoloModel(appContext, "yolo26n-seg_w8a32.tflite", includeMasks = true)
            .also { segmenter = it }
        return model.predict(bitmap, threshold, maxObjects)
    }

    @Synchronized
    override fun close() {
        detector?.close()
        segmenter?.close()
        detector = null
        segmenter = null
    }

    private inner class YoloModel(
        context: Context,
        assetName: String,
        private val includeMasks: Boolean
    ) : AutoCloseable {
        private val inputBitmap = Bitmap.createBitmap(YOLO_INPUT_SIZE, YOLO_INPUT_SIZE, Bitmap.Config.ARGB_8888)
        private val canvas = Canvas(inputBitmap)
        private val paint = Paint(Paint.FILTER_BITMAP_FLAG)
        private val inputPixels = IntArray(YOLO_INPUT_SIZE * YOLO_INPUT_SIZE)
        private val headChannels = 4 + CLASS_COUNT + if (includeMasks) MASK_CHANNELS else 0
        private val interpreter: Interpreter
        private val inputBuffer: ByteBuffer
        private val headIndex: Int
        private val headShape: IntArray
        private val protoIndex: Int?
        private val protoShape: IntArray?
        private val outputBuffers = mutableMapOf<Int, Any>()

        init {
            interpreter = Interpreter(
                mapAsset(context, assetName),
                Interpreter.Options()
                    .setNumThreads(Runtime.getRuntime().availableProcessors().minus(1).coerceIn(1, 4))
                    .setUseXNNPACK(true)
            )
            interpreter.allocateTensors()

            val inputShape = interpreter.getInputTensor(0).shape()
            require(inputShape.contentEquals(intArrayOf(1, 3, YOLO_INPUT_SIZE, YOLO_INPUT_SIZE))) {
                "Unexpected input tensor for $assetName: ${inputShape.contentToString()}"
            }
            inputBuffer = ByteBuffer.allocateDirect(interpreter.getInputTensor(0).numBytes())
                .order(ByteOrder.nativeOrder())

            val outputShapes = (0 until interpreter.outputTensorCount).map {
                interpreter.getOutputTensor(it).shape()
            }
            headIndex = outputShapes.indexOfFirst { it.size == 3 }
            require(headIndex >= 0) { "No YOLO detection head found in $assetName" }
            headShape = outputShapes[headIndex]
            require(headShape[0] == 1 && (headShape[1] == headChannels || headShape[2] == headChannels)) {
                "Unexpected detection head for $assetName: ${headShape.contentToString()}"
            }
            protoIndex = if (includeMasks) outputShapes.indexOfFirst { it.size == 4 }.takeIf { it >= 0 } else null
            require(!includeMasks || protoIndex != null) { "No mask prototypes found in $assetName" }
            protoShape = protoIndex?.let { outputShapes[it] }

            for (index in outputShapes.indices) {
                outputBuffers[index] = ByteBuffer.allocateDirect(interpreter.getOutputTensor(index).numBytes())
                    .order(ByteOrder.nativeOrder())
            }
        }

        fun predict(bitmap: Bitmap, threshold: Float, maxObjects: Int): List<YoloPrediction> {
            val transform = prepareInput(bitmap)
            inputBuffer.rewind()
            outputBuffers.values.forEach { (it as ByteBuffer).rewind() }
            interpreter.runForMultipleInputsOutputs(arrayOf(inputBuffer), outputBuffers)
            val head = outputBuffers.getValue(headIndex) as ByteBuffer
            val candidates = decodeCandidates(head, transform, threshold, maxObjects)
            val prototypes = protoIndex?.let { outputBuffers[it] as ByteBuffer }

            return candidates.mapNotNull { candidate ->
                val mask = if (prototypes != null) createSourceMask(head, prototypes, candidate, transform) else null
                if (includeMasks && (mask == null || mask.none { it.toInt() != 0 })) {
                    null
                } else {
                    YoloPrediction(
                        classId = candidate.classId,
                        label = labels.getOrElse(candidate.classId) { "Object" },
                        confidence = candidate.confidence,
                        left = candidate.left,
                        top = candidate.top,
                        right = candidate.right,
                        bottom = candidate.bottom,
                        mask = mask
                    )
                }
            }
        }

        private fun prepareInput(bitmap: Bitmap): LetterboxTransform {
            val transform = LetterboxTransform.create(bitmap.width, bitmap.height)
            canvas.drawColor(Color.rgb(114, 114, 114))
            canvas.drawBitmap(
                bitmap,
                null,
                Rect(
                    transform.padLeft,
                    transform.padTop,
                    transform.padLeft + transform.resizedWidth,
                    transform.padTop + transform.resizedHeight
                ),
                paint
            )
            inputBitmap.getPixels(inputPixels, 0, YOLO_INPUT_SIZE, 0, 0, YOLO_INPUT_SIZE, YOLO_INPUT_SIZE)
            inputBuffer.clear()
            for (channel in 0..2) {
                for (pixel in inputPixels) {
                    val value = when (channel) {
                        0 -> Color.red(pixel)
                        1 -> Color.green(pixel)
                        else -> Color.blue(pixel)
                    }
                    inputBuffer.putFloat(value / 255f)
                }
            }
            inputBuffer.rewind()
            return transform
        }

        private fun decodeCandidates(
            head: ByteBuffer,
            transform: LetterboxTransform,
            threshold: Float,
            maxObjects: Int
        ): List<Candidate> {
            val channelMajor = headShape[1] == headChannels
            val anchors = if (channelMajor) headShape[2] else headShape[1]
            fun value(channel: Int, anchor: Int): Float {
                val index = if (channelMajor) channel * anchors + anchor else anchor * headChannels + channel
                return head.getFloat(index * Float.SIZE_BYTES)
            }

            val candidates = ArrayList<Candidate>()
            for (anchor in 0 until anchors) {
                var classId = 0
                var confidence = 0f
                for (index in 0 until CLASS_COUNT) {
                    val score = value(4 + index, anchor)
                    if (score > confidence) {
                        confidence = score
                        classId = index
                    }
                }
                if (confidence < threshold.coerceIn(0f, 1f)) continue

                val centerX = value(0, anchor) * YOLO_INPUT_SIZE
                val centerY = value(1, anchor) * YOLO_INPUT_SIZE
                val boxWidth = value(2, anchor) * YOLO_INPUT_SIZE
                val boxHeight = value(3, anchor) * YOLO_INPUT_SIZE
                val modelLeft = (centerX - boxWidth / 2f).coerceIn(0f, YOLO_INPUT_SIZE.toFloat())
                val modelTop = (centerY - boxHeight / 2f).coerceIn(0f, YOLO_INPUT_SIZE.toFloat())
                val modelRight = (centerX + boxWidth / 2f).coerceIn(0f, YOLO_INPUT_SIZE.toFloat())
                val modelBottom = (centerY + boxHeight / 2f).coerceIn(0f, YOLO_INPUT_SIZE.toFloat())
                if (modelRight <= modelLeft || modelBottom <= modelTop) continue
                candidates += Candidate(
                    anchor,
                    classId,
                    confidence,
                    modelLeft,
                    modelTop,
                    modelRight,
                    modelBottom,
                    transform.sourceX(modelLeft),
                    transform.sourceY(modelTop),
                    transform.sourceX(modelRight),
                    transform.sourceY(modelBottom)
                )
            }

            val selected = mutableListOf<Candidate>()
            for (candidate in candidates.sortedByDescending { it.confidence }) {
                if (selected.none { it.classId == candidate.classId && intersectionOverUnion(it, candidate) > NMS_IOU }) {
                    selected += candidate
                    if (selected.size >= maxObjects.coerceIn(1, 5)) break
                }
            }
            return selected
        }

        private fun createSourceMask(
            head: ByteBuffer,
            prototypes: ByteBuffer,
            candidate: Candidate,
            transform: LetterboxTransform
        ): ByteArray? {
            val shape = protoShape ?: return null
            val channelMajor = shape[1] == MASK_CHANNELS
            val height = if (channelMajor) shape[2] else shape[1]
            val width = if (channelMajor) shape[3] else shape[2]
            fun prototype(channel: Int, y: Int, x: Int): Float {
                val index = if (channelMajor) {
                    channel * height * width + y * width + x
                } else {
                    (y * width + x) * MASK_CHANNELS + channel
                }
                return prototypes.getFloat(index * Float.SIZE_BYTES)
            }
            val anchors = if (headShape[1] == headChannels) headShape[2] else headShape[1]
            val headChannelMajor = headShape[1] == headChannels
            fun coefficient(channel: Int): Float {
                val index = if (headChannelMajor) {
                    channel * anchors + candidate.anchor
                } else {
                    candidate.anchor * headChannels + channel
                }
                return head.getFloat(index * Float.SIZE_BYTES)
            }

            val protoMask = ByteArray(width * height)
            for (y in 0 until height) {
                for (x in 0 until width) {
                    var logit = 0f
                    for (channel in 0 until MASK_CHANNELS) {
                        logit += coefficient(4 + CLASS_COUNT + channel) * prototype(channel, y, x)
                    }
                    if (logit > 0f) protoMask[y * width + x] = 1
                }
            }

            val mask = ByteArray(transform.sourceWidth * transform.sourceHeight)
            val left = candidate.left.roundToInt().coerceIn(0, transform.sourceWidth - 1)
            val top = candidate.top.roundToInt().coerceIn(0, transform.sourceHeight - 1)
            val right = candidate.right.roundToInt().coerceIn(left + 1, transform.sourceWidth)
            val bottom = candidate.bottom.roundToInt().coerceIn(top + 1, transform.sourceHeight)
            for (y in top until bottom) {
                val modelY = transform.padTop + (y + 0.5f) * transform.scaleY
                val protoY = (modelY * height / YOLO_INPUT_SIZE).toInt().coerceIn(0, height - 1)
                for (x in left until right) {
                    val modelX = transform.padLeft + (x + 0.5f) * transform.scaleX
                    val protoX = (modelX * width / YOLO_INPUT_SIZE).toInt().coerceIn(0, width - 1)
                    if (protoMask[protoY * width + protoX].toInt() != 0) {
                        mask[y * transform.sourceWidth + x] = 1
                    }
                }
            }
            return mask
        }

        private fun intersectionOverUnion(first: Candidate, second: Candidate): Float {
            val width = max(0f, min(first.modelRight, second.modelRight) - max(first.modelLeft, second.modelLeft))
            val height = max(0f, min(first.modelBottom, second.modelBottom) - max(first.modelTop, second.modelTop))
            val intersection = width * height
            val firstArea = (first.modelRight - first.modelLeft) * (first.modelBottom - first.modelTop)
            val secondArea = (second.modelRight - second.modelLeft) * (second.modelBottom - second.modelTop)
            return intersection / (firstArea + secondArea - intersection).coerceAtLeast(1f)
        }

        override fun close() {
            interpreter.close()
            inputBitmap.recycle()
        }

        private data class Candidate(
            val anchor: Int,
            val classId: Int,
            val confidence: Float,
            val modelLeft: Float,
            val modelTop: Float,
            val modelRight: Float,
            val modelBottom: Float,
            val left: Float,
            val top: Float,
            val right: Float,
            val bottom: Float
        )
    }

    private companion object {
        const val CLASS_COUNT = 80
        const val MASK_CHANNELS = 32
        const val NMS_IOU = 0.45f

        fun mapAsset(context: Context, assetName: String): MappedByteBuffer =
            context.assets.openFd(assetName).use { descriptor ->
                FileInputStream(descriptor.fileDescriptor).channel.use { channel ->
                    channel.map(FileChannel.MapMode.READ_ONLY, descriptor.startOffset, descriptor.declaredLength)
                }
            }
    }
}