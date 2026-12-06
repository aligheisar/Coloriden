package com.example.analysis

internal class LiveDetectionTracker(
    private val matchThreshold: Float = 0.3f,
    private val staleAfterMs: Long = 1400L
) {
    private data class Track(val box: LiveDetectionBox, val updatedAtMs: Long)

    private var tracks = emptyList<Track>()
    private var nextTrackingId = 1

    @Synchronized
    fun update(detections: List<LiveDetectionBox>, nowMs: Long): List<LiveDetectionBox> {
        val unmatched = tracks.filter { nowMs - it.updatedAtMs <= staleAfterMs }.toMutableList()
        val updatedTracks = mutableListOf<Track>()
        val results = detections.map { detection ->
            val match = unmatched
                .asSequence()
                .filter { it.box.label == detection.label }
                .map { it to intersectionOverUnion(it.box, detection) }
                .filter { it.second >= matchThreshold }
                .maxByOrNull { it.second }
                ?.first

            if (match == null) {
                detection.copy(trackingId = nextTrackingId++).also {
                    updatedTracks += Track(it, nowMs)
                }
            } else {
                unmatched.remove(match)
                detection.copy(trackingId = match.box.trackingId).also {
                    updatedTracks += Track(it, nowMs)
                }
            }
        }
        tracks = unmatched + updatedTracks
        return results
    }

    private fun intersectionOverUnion(first: LiveDetectionBox, second: LiveDetectionBox): Float {
        val intersectionWidth = (minOf(first.right, second.right) - maxOf(first.left, second.left)).coerceAtLeast(0f)
        val intersectionHeight = (minOf(first.bottom, second.bottom) - maxOf(first.top, second.top)).coerceAtLeast(0f)
        val intersection = intersectionWidth * intersectionHeight
        val firstArea = (first.right - first.left).coerceAtLeast(0f) *
            (first.bottom - first.top).coerceAtLeast(0f)
        val secondArea = (second.right - second.left).coerceAtLeast(0f) *
            (second.bottom - second.top).coerceAtLeast(0f)
        return intersection / (firstArea + secondArea - intersection).coerceAtLeast(0.0001f)
    }
}