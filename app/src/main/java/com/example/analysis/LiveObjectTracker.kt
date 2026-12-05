package com.example.analysis

import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

data class RawLiveDetection(
    val left: Float,
    val top: Float,
    val right: Float,
    val bottom: Float,
    val label: String,
    val confidence: Float,
    val dominantArgb: Int
)

/**
 * Temporal tracker for live camera object detections:
 * - Assigns stable integer tracking IDs via IoU + label matching
 * - Smooths bounding box positions/sizes with EMA and micro-jitter deadband
 * - Prevents label flipping via 2-frame hysteresis
 * - Holds missed tracks briefly so transient 1-2 frame dropouts don't cause flicker
 */
class LiveObjectTracker(
    private val maxHoldMissedFrames: Int = 2,
    private val maxStaleMillis: Long = 520L,
    private val emaAlpha: Float = 0.45f,
    private val deadbandThreshold: Float = 0.006f
) {
    private data class TrackState(
        val id: Int,
        var left: Float,
        var top: Float,
        var right: Float,
        var bottom: Float,
        var label: String,
        var confidence: Float,
        var dominantArgb: Int,
        var pendingLabel: String? = null,
        var pendingLabelStreak: Int = 0,
        var missedFrames: Int = 0,
        var lastSeenMs: Long
    )

    private var nextTrackId = 1
    private val activeTracks = mutableListOf<TrackState>()

    @Synchronized
    fun reset() {
        activeTracks.clear()
    }

    @Synchronized
    fun update(
        detections: List<RawLiveDetection>,
        maxObjects: Int,
        nowMs: Long = System.currentTimeMillis()
    ): List<LiveDetectionBox> {
        val matchedTrackIndices = HashSet<Int>()
        val matchedDetectionIndices = HashSet<Int>()

        data class MatchCandidate(val trackIdx: Int, val detIdx: Int, val score: Float)

        val candidates = mutableListOf<MatchCandidate>()
        activeTracks.forEachIndexed { tIdx, track ->
            detections.forEachIndexed { dIdx, det ->
                val iou = computeIoU(
                    track.left, track.top, track.right, track.bottom,
                    det.left, det.top, det.right, det.bottom
                )
                if (iou >= 0.22f) {
                    val labelBonus = if (track.label.equals(det.label, ignoreCase = true)) 0.12f else 0f
                    candidates += MatchCandidate(tIdx, dIdx, iou + labelBonus)
                }
            }
        }
        candidates.sortByDescending { it.score }

        for (candidate in candidates) {
            if (candidate.trackIdx in matchedTrackIndices || candidate.detIdx in matchedDetectionIndices) {
                continue
            }
            matchedTrackIndices += candidate.trackIdx
            matchedDetectionIndices += candidate.detIdx

            val track = activeTracks[candidate.trackIdx]
            val det = detections[candidate.detIdx]

            track.left = smoothCoord(track.left, det.left)
            track.top = smoothCoord(track.top, det.top)
            track.right = smoothCoord(track.right, det.right)
            track.bottom = smoothCoord(track.bottom, det.bottom)
            track.dominantArgb = det.dominantArgb
            track.missedFrames = 0
            track.lastSeenMs = nowMs

            if (track.label.equals(det.label, ignoreCase = true)) {
                track.confidence = track.confidence * 0.4f + det.confidence * 0.6f
                track.pendingLabel = null
                track.pendingLabelStreak = 0
            } else if (det.confidence >= track.confidence + 0.14f) {
                track.label = det.label
                track.confidence = det.confidence
                track.pendingLabel = null
                track.pendingLabelStreak = 0
            } else {
                if (track.pendingLabel.equals(det.label, ignoreCase = true)) {
                    track.pendingLabelStreak += 1
                    if (track.pendingLabelStreak >= 2) {
                        track.label = det.label
                        track.confidence = det.confidence
                        track.pendingLabel = null
                        track.pendingLabelStreak = 0
                    }
                } else {
                    track.pendingLabel = det.label
                    track.pendingLabelStreak = 1
                }
            }
        }

        // Age unmatched tracks and prune expired ones
        val iterator = activeTracks.listIterator()
        var idx = 0
        while (iterator.hasNext()) {
            val track = iterator.next()
            if (idx !in matchedTrackIndices) {
                track.missedFrames += 1
                if (track.missedFrames > maxHoldMissedFrames || nowMs - track.lastSeenMs > maxStaleMillis) {
                    iterator.remove()
                }
            }
            idx++
        }

        // Spawn tracks for unmatched detections
        detections.forEachIndexed { dIdx, det ->
            if (dIdx !in matchedDetectionIndices && activeTracks.size < maxObjects.coerceIn(1, 5) * 2) {
                activeTracks += TrackState(
                    id = nextTrackId++,
                    left = det.left,
                    top = det.top,
                    right = det.right,
                    bottom = det.bottom,
                    label = det.label,
                    confidence = det.confidence,
                    dominantArgb = det.dominantArgb,
                    lastSeenMs = nowMs
                )
            }
        }

        return activeTracks
            .sortedWith(
                compareBy<TrackState> { it.missedFrames }
                    .thenByDescending { it.confidence }
                    .thenBy { it.id }
            )
            .take(maxObjects.coerceIn(1, 5))
            .map {
                LiveDetectionBox(
                    trackingId = it.id,
                    left = it.left.coerceIn(0f, 1f),
                    top = it.top.coerceIn(0f, 1f),
                    right = it.right.coerceIn(0f, 1f),
                    bottom = it.bottom.coerceIn(0f, 1f),
                    label = it.label,
                    confidence = it.confidence.coerceIn(0f, 1f),
                    dominantArgb = it.dominantArgb
                )
            }
    }

    private fun smoothCoord(previous: Float, target: Float): Float {
        if (abs(target - previous) < deadbandThreshold) return previous
        return previous + (target - previous) * emaAlpha
    }

    companion object {
        fun computeIoU(
            l1: Float, t1: Float, r1: Float, b1: Float,
            l2: Float, t2: Float, r2: Float, b2: Float
        ): Float {
            val interL = max(l1, l2)
            val interT = max(t1, t2)
            val interR = min(r1, r2)
            val interB = min(b1, b2)
            val interW = (interR - interL).coerceAtLeast(0f)
            val interH = (interB - interT).coerceAtLeast(0f)
            val interArea = interW * interH
            if (interArea <= 0f) return 0f

            val area1 = ((r1 - l1).coerceAtLeast(0f)) * ((b1 - t1).coerceAtLeast(0f))
            val area2 = ((r2 - l2).coerceAtLeast(0f)) * ((b2 - t2).coerceAtLeast(0f))
            val union = (area1 + area2 - interArea).coerceAtLeast(1e-6f)
            return interArea / union
        }
    }
}
