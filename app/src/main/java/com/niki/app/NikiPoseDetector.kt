
package com.niki.app

import android.graphics.Bitmap
import com.google.android.gms.tasks.Task
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.pose.PoseDetection
import com.google.mlkit.vision.pose.PoseLandmark
import com.google.mlkit.vision.pose.defaults.PoseDetectorOptions
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

/**
 * Body landmark detection result for NIKI PhotoRig.
 *
 * Landmark coordinates are normalized:
 * x = 0.0 to 1.0 across the image width
 * y = 0.0 to 1.0 across the image height
 */
data class NikiPoseDetectionResult(
    val imageWidth: Int,
    val imageHeight: Int,
    val landmarks: Map<String, NikiRigPoint>,
    val confidence: Map<String, Float>
) {
    fun hasLandmark(name: String): Boolean =
        landmarks.containsKey(name)

    fun confidenceOf(name: String): Float =
        confidence[name] ?: 0f
}

/**
 * Detects human body joints using Google ML Kit.
 *
 * These landmarks will guide NIKI's independent arm and leg rigging.
 */
object NikiPoseDetector {

    private val landmarkTypes = listOf(
        "nose" to PoseLandmark.NOSE,

        "left_shoulder" to PoseLandmark.LEFT_SHOULDER,
        "right_shoulder" to PoseLandmark.RIGHT_SHOULDER,

        "left_elbow" to PoseLandmark.LEFT_ELBOW,
        "right_elbow" to PoseLandmark.RIGHT_ELBOW,

        "left_wrist" to PoseLandmark.LEFT_WRIST,
        "right_wrist" to PoseLandmark.RIGHT_WRIST,

        "left_hip" to PoseLandmark.LEFT_HIP,
        "right_hip" to PoseLandmark.RIGHT_HIP,

        "left_knee" to PoseLandmark.LEFT_KNEE,
        "right_knee" to PoseLandmark.RIGHT_KNEE,

        "left_ankle" to PoseLandmark.LEFT_ANKLE,
        "right_ankle" to PoseLandmark.RIGHT_ANKLE,

        "left_heel" to PoseLandmark.LEFT_HEEL,
        "right_heel" to PoseLandmark.RIGHT_HEEL,

        "left_foot_index" to PoseLandmark.LEFT_FOOT_INDEX,
        "right_foot_index" to PoseLandmark.RIGHT_FOOT_INDEX
    )

    /**
     * Detects the most prominent person's body pose.
     *
     * Returns null if no usable body landmarks are detected.
     */
    suspend fun detect(bitmap: Bitmap): NikiPoseDetectionResult? {

        require(bitmap.width >= 256 && bitmap.height >= 256) {
            "Image must be at least 256 x 256 pixels."
        }

        val options = PoseDetectorOptions.Builder()
            .setDetectorMode(
                PoseDetectorOptions.SINGLE_IMAGE_MODE
            )
            .build()

        val detector = PoseDetection.getClient(options)

        try {
            val image = InputImage.fromBitmap(bitmap, 0)

            val pose = detector.process(image).awaitNikiPose()

            val detectedLandmarks =
                mutableMapOf<String, NikiRigPoint>()

            val detectedConfidence =
                mutableMapOf<String, Float>()

            for ((name, type) in landmarkTypes) {

                val landmark = pose.getPoseLandmark(type)
                    ?: continue

                val x = landmark.position.x / bitmap.width.toFloat()
                val y = landmark.position.y / bitmap.height.toFloat()

                val likelihood =
                    landmark.inFrameLikelihood.coerceIn(0f, 1f)

                detectedLandmarks[name] = NikiRigPoint(
                    x = x,
                    y = y
                )

                detectedConfidence[name] = likelihood
            }

            if (detectedLandmarks.isEmpty()) {
                return null
            }

            return NikiPoseDetectionResult(
                imageWidth = bitmap.width,
                imageHeight = bitmap.height,
                landmarks = detectedLandmarks,
                confidence = detectedConfidence
            )

        } finally {
            detector.close()
        }
    }

    private suspend fun <T> Task<T>.awaitNikiPose(): T =
        suspendCancellableCoroutine { continuation ->

            addOnSuccessListener { result ->
                if (continuation.isActive) {
                    continuation.resume(result)
                }
            }

            addOnFailureListener { error ->
                if (continuation.isActive) {
                    continuation.resumeWithException(error)
                }
            }

            addOnCanceledListener {
                continuation.cancel()
            }
        }
}
