package com.basira.app.recognition

import kotlin.math.roundToInt

/**
 * Multi-Model Weighted Ensemble Fusion Engine for blind-safe banknote recognition.
 *
 * Combines independent votes from:
 * 1. YOLOv8 INT8 ONNX Neural Detector (multi-angle TTA)
 * 2. ML Kit On-Device OCR (4-way rotation 0/90/180/270)
 * 3. ORB Keypoint Vault (rotation & scale invariant)
 * 4. Arabic Front Structural Detector
 * 5. Rotation-Invariant HSV Color Signature & Metal Coin Annulus Detector
 *
 * Applies consensus boosting when 2+ independent models agree and enforces a strict
 * blind-safety confidence floor so low-confidence guesses are never mis-announced.
 */
data class ModelVote(
    val modelName: String,
    val weight: Float,
    val result: RecognitionResult
)

object EnsembleBanknoteFusion {

    private const val SINGLE_MODEL_MIN_CONFIDENCE = 60
    private const val CONSENSUS_BOOST_PER_EXTRA_MODEL = 10

    fun fuse(votes: List<ModelVote>): RecognitionResult? {
        if (votes.isEmpty()) return null

        // Group votes by normalized (currencyCode, denominationBucket)
        data class Key(val code: String, val denomBucket: Long)

        val buckets = LinkedHashMap<Key, MutableList<ModelVote>>()
        for (v in votes) {
            val d = ((v.result.denomination ?: -1.0) * 100.0).roundToInt().toLong()
            val key = Key(v.result.currencyCode, d)
            buckets.getOrPut(key) { mutableListOf() }.add(v)
        }

        var bestResult: RecognitionResult? = null
        var bestScore = -1f

        for ((_, group) in buckets) {
            // A visual match (color, shape, coin ring, taught sample or YOLO) is
            // not currency identity evidence. Require OCR to recognize the
            // currency and denomination before any model can be announced.
            if (group.none { it.modelName == "MLKIT_OCR_4WAY" }) continue
            val distinctModels = group.map { it.modelName }.toSet().size
            var weightedConf = 0f
            var weightSum = 0f
            var topVote = group[0]

            for (v in group) {
                val c = v.result.confidence.toFloat().coerceIn(0f, 100f)
                weightedConf += c * v.weight
                weightSum += v.weight
                if (v.result.confidence * v.weight > topVote.result.confidence * topVote.weight) {
                    topVote = v
                }
            }

            val baseConf = if (weightSum > 0f) weightedConf / weightSum else topVote.result.confidence.toFloat()
            val consensusBoost = if (distinctModels >= 2) {
                ((distinctModels - 1) * CONSENSUS_BOOST_PER_EXTRA_MODEL).toFloat()
            } else {
                0f
            }
            val finalConf = (baseConf + consensusBoost).roundToInt().coerceIn(0, 99)

            // Blind-safety threshold: never announce a weak single-model guess
            if (distinctModels == 1 && finalConf < SINGLE_MODEL_MIN_CONFIDENCE) {
                continue
            }

            val score = finalConf + (distinctModels * 8f)
            if (score > bestScore) {
                bestScore = score
                bestResult = topVote.result.copy(
                    confidence = finalConf,
                    source = if (distinctModels >= 2) RecognitionSource.HYBRID_OCR_COLOR else topVote.result.source
                )
            }
        }

        return bestResult
    }
}
