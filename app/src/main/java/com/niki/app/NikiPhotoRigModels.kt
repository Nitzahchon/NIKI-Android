
package com.niki.app

import android.graphics.Bitmap
import android.graphics.Rect

data class NikiRigPoint(
    val x: Float,
    val y: Float
)

/**
 * Body joint detected or manually positioned on a character.
 * NikiRigJoint remains defined in its own existing file.
 */
data class NikiCharacterRigData(
    val characterId: String,
    val joints: Map<String, NikiRigJoint> = emptyMap(),
    val boneIds: List<String> = emptyList(),
    val graph: NikiRigGraph? = null,
    val isSegmented: Boolean = false,
    val segmentationStatus: String = "not_available",
    val rigGenerated: Boolean = false
)

data class NikiDetectedPerson(
    val id: String,
    val displayName: String,
    val faceBounds: Rect,
    val normalizedFaceBounds: List<Float>,
    val landmarks: Map<String, NikiRigPoint>,
    val headYaw: Float,
    val headPitch: Float,
    val headRoll: Float,
    val smilingProbability: Float?,
    val leftEyeOpenProbability: Float?,
    val rightEyeOpenProbability: Float?,
    val faceRig: NikiFaceRig? = null,
    val characterRig: NikiCharacterRigData? = null,
    val characterType: String = "unknown",
    val detectionConfidence: Float = 1f
)

/**
 * PhotoRig project containing face detection and foreground segmentation.
 *
 * Segmentation separates the foreground from the source photograph.
 * It does not reconstruct the background behind the removed subject.
 */
data class NikiPhotoRigProject(
    val projectId: String,
    val sourceWidth: Int,
    val sourceHeight: Int,
    val people: List<NikiDetectedPerson>,
    val rigVersion: Int = 2,
    val rigType: String = "multi_face_landmark_rig_v2",
    val createdAtMillis: Long = System.currentTimeMillis(),
    val selectedCharacterId: String? = null,
    val animationReady: Boolean = false,
    val backgroundPreserved: Boolean = false,

    // Original photograph.
    val sourceImage: Bitmap? = null,

    // Segmented foreground character with transparency.
    val foregroundCutout: Bitmap? = null,

    // Foreground confidence/alpha mask.
    val foregroundMask: Bitmap? = null,

    // completed, failed, or not_available.
    val segmentationStatus: String = "not_available"
) {
    val personCount: Int
        get() = people.size

    val hasFacialRig: Boolean
        get() = people.any { it.faceRig != null }

    val hasBodyRig: Boolean
        get() = people.any { it.characterRig != null }

    val characterIds: List<String>
        get() = people.map { it.id }

    val hasForegroundSegmentation: Boolean
        get() = foregroundCutout != null &&
            foregroundMask != null
}
