
package com.niki.app

import android.graphics.Bitmap
import android.graphics.Rect

/**
 * Normalized point on the original photograph.
 */
data class NikiRigPoint(
    val x: Float,
    val y: Float
)

/**
 * One independently movable photographic body part.
 *
 * imageLeft and imageTop record the original top-left
 * position of the cropped bitmap in the source photograph.
 */
data class NikiLimbLayer(
    val partId: String,
    val bitmap: Bitmap,
    val pivot: NikiRigPoint,
    val startJoint: NikiRigPoint,
    val endJoint: NikiRigPoint,
    val rotationDegrees: Float = 0f,
    val confidence: Float = 1f,
    val drawOrder: Int = 0,
    val isVisible: Boolean = true,
    val imageLeft: Int = 0,
    val imageTop: Int = 0
)

/**
 * Collection of independently extracted body parts.
 */
data class NikiBodyRigLayers(
    val leftUpperArm: NikiLimbLayer? = null,
    val leftLowerArm: NikiLimbLayer? = null,
    val rightUpperArm: NikiLimbLayer? = null,
    val rightLowerArm: NikiLimbLayer? = null,
    val leftUpperLeg: NikiLimbLayer? = null,
    val leftLowerLeg: NikiLimbLayer? = null,
    val rightUpperLeg: NikiLimbLayer? = null,
    val rightLowerLeg: NikiLimbLayer? = null,
    val head: NikiLimbLayer? = null,
    val torso: NikiLimbLayer? = null
) {
    val allLayers: List<NikiLimbLayer>
        get() = listOfNotNull(
            leftUpperArm,
            leftLowerArm,
            rightUpperArm,
            rightLowerArm,
            leftUpperLeg,
            leftLowerLeg,
            rightUpperLeg,
            rightLowerLeg,
            head,
            torso
        )
}

/**
 * Data for one detected and rigged character.
 */
data class NikiCharacterRigData(
    val characterId: String,
    val joints: Map<String, NikiRigJoint> = emptyMap(),
    val boneIds: List<String> = emptyList(),
    val graph: NikiRigGraph? = null,
    val isSegmented: Boolean = false,
    val segmentationStatus: String = "not_available",
    val rigGenerated: Boolean = false,
    val poseDetection: NikiPoseDetectionResult? = null,
    val limbLayers: NikiBodyRigLayers? = null
)

/**
 * Information about a detected person.
 */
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
 * Complete NIKI PhotoRig project.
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
    val sourceImage: Bitmap? = null,
    val foregroundCutout: Bitmap? = null,
    val foregroundMask: Bitmap? = null,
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

    val hasIndependentLimbLayers: Boolean
        get() = people.any {
            it.characterRig?.limbLayers?.allLayers?.isNotEmpty() == true
        }
}
