package com.example.analysis

import android.graphics.Bitmap
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.label.ImageLabeling
import com.google.mlkit.vision.label.defaults.ImageLabelerOptions
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlin.coroutines.resume
import kotlin.math.roundToInt

data class IdentifiedObjectResult(
    val primaryLabel: String,
    val confidencePercent: Int,
    val secondaryLabels: List<String>
)

object OfflineObjectIdentifier {

    private val genericLabels = setOf(
        "material property",
        "pattern",
        "color",
        "rectangle",
        "square",
        "circle",
        "font",
        "line",
        "symmetry",
        "snapshot",
        "photography",
        "still life"
    )

    private val labeler by lazy {
        val options = ImageLabelerOptions.Builder()
            .setConfidenceThreshold(0.35f)
            .build()
        ImageLabeling.getClient(options)
    }

    suspend fun identify(
        croppedBitmap: Bitmap,
        confidenceThreshold: Float = 0.45f,
        fallbackLabel: String = "Captured Object"
    ): IdentifiedObjectResult =
        suspendCancellableCoroutine { continuation ->
            val inputImage = InputImage.fromBitmap(croppedBitmap, 0)
            labeler.process(inputImage)
                .addOnSuccessListener { labels ->
                    if (!continuation.isActive) return@addOnSuccessListener
                    val sorted = labels
                        .filter { it.confidence >= confidenceThreshold }
                        .sortedByDescending { it.confidence }

                    val concrete = sorted.firstOrNull {
                        it.text.lowercase() !in genericLabels
                    } ?: sorted.firstOrNull()

                    if (concrete == null) {
                        continuation.resume(
                            IdentifiedObjectResult(
                                primaryLabel = fallbackLabel,
                                confidencePercent = 0,
                                secondaryLabels = emptyList()
                            )
                        )
                    } else {
                        val secondary = sorted
                            .filter { it.text != concrete.text }
                            .take(3)
                            .map { it.text }
                        continuation.resume(
                            IdentifiedObjectResult(
                                primaryLabel = concrete.text,
                                confidencePercent = (concrete.confidence * 100f).roundToInt(),
                                secondaryLabels = secondary
                            )
                        )
                    }
                }
                .addOnFailureListener {
                    if (!continuation.isActive) return@addOnFailureListener
                    continuation.resume(
                        IdentifiedObjectResult(
                            primaryLabel = fallbackLabel,
                            confidencePercent = 0,
                            secondaryLabels = emptyList()
                        )
                    )
                }
        }
}
