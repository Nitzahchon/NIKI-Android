
package com.niki.app

import android.graphics.Bitmap
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

/**
 * Extracts independently movable arm and leg image layers.
 *
 * Each extracted layer retains the dimensions of the original image.
 * Transparent pixels outside the limb are preserved.
 *
 * This is an initial automatic limb extraction system. It uses
 * pose landmarks to estimate limb boundaries and the ML Kit
 * foreground mask to avoid extracting background pixels.
 */
object NikiLimbSegmenter {

    private data class LimbDefinition(
        val id: String,
        val startName: String,
        val endName: String,
        val widthRatio: Float,
        val drawOrder: Int,
        val pivotAtStart: Boolean
    )

    private val limbDefinitions = listOf(
        LimbDefinition(
            "left_upper_arm",
            "left_shoulder",
            "left_elbow",
            0.22f,
            30,
            true
        ),
        LimbDefinition(
            "left_lower_arm",
            "left_elbow",
            "left_wrist",
            0.19f,
            40,
            true
        ),
        LimbDefinition(
            "right_upper_arm",
            "right_shoulder",
            "right_elbow",
            0.22f,
            30,
            true
        ),
        LimbDefinition(
            "right_lower_arm",
            "right_elbow",
            "right_wrist",
            0.19f,
            40,
            true
        ),
        LimbDefinition(
            "left_upper_leg",
            "left_hip",
            "left_knee",
            0.29f,
            20,
            true
        ),
        LimbDefinition(
            "left_lower_leg",
            "left_knee",
            "left_ankle",
            0.23f,
            10,
            true
        ),
        LimbDefinition(
            "right_upper_leg",
            "right_hip",
            "right_knee",
            0.29f,
            20,
            true
        ),
        LimbDefinition(
            "right_lower_leg",
            "right_knee",
            "right_ankle",
            0.23f,
            10,
            true
        )
    )

    /**
     * Extracts all detectable limbs.
     *
     * @param segmentation Foreground cutout and mask from
     * NikiPhotoSegmentation.
     * @param pose Body landmarks from NikiPoseDetector.
     *
     * Returns NikiBodyRigLayers containing the extracted layers.
     */
    fun segment(
        segmentation: NikiPhotoSegmentationResult,
        pose: NikiPoseDetectionResult
    ): NikiBodyRigLayers {

        val foreground = segmentation.foregroundCutout
        val mask = segmentation.foregroundMask

        require(
            foreground.width == pose.imageWidth &&
            foreground.height == pose.imageHeight
        ) {
            "Pose and foreground image dimensions do not match."
        }

        require(
            mask.width == foreground.width &&
            mask.height == foreground.height
        ) {
            "Foreground mask dimensions do not match the cutout."
        }

        val extracted = mutableMapOf<String, NikiLimbLayer>()

        for (definition in limbDefinitions) {

            val start = pose.landmarks[definition.startName]
                ?: continue

            val end = pose.landmarks[definition.endName]
                ?: continue

            val startConfidence =
                pose.confidenceOf(definition.startName)

            val endConfidence =
                pose.confidenceOf(definition.endName)

            if (startConfidence < MIN_CONFIDENCE ||
                endConfidence < MIN_CONFIDENCE
            ) {
                continue
            }

            val layer = extractLimb(
                foreground = foreground,
                mask = mask,
                definition = definition,
                start = start,
                end = end,
                confidence = min(
                    startConfidence,
                    endConfidence
                )
            ) ?: continue

            extracted[definition.id] = layer
        }

        return NikiBodyRigLayers(
            leftUpperArm = extracted["left_upper_arm"],
            leftLowerArm = extracted["left_lower_arm"],
            rightUpperArm = extracted["right_upper_arm"],
            rightLowerArm = extracted["right_lower_arm"],

            leftUpperLeg = extracted["left_upper_leg"],
            leftLowerLeg = extracted["left_lower_leg"],
            rightUpperLeg = extracted["right_upper_leg"],
            rightLowerLeg = extracted["right_lower_leg"]
        )
    }

    private fun extractLimb(
        foreground: Bitmap,
        mask: Bitmap,
        definition: LimbDefinition,
        start: NikiRigPoint,
        end: NikiRigPoint,
        confidence: Float
    ): NikiLimbLayer? {

        val width = foreground.width
        val height = foreground.height

        val startX = start.x.coerceIn(0f, 1f) * width
        val startY = start.y.coerceIn(0f, 1f) * height

        val endX = end.x.coerceIn(0f, 1f) * width
        val endY = end.y.coerceIn(0f, 1f) * height

        val dx = endX - startX
        val dy = endY - startY

        val segmentLength = sqrt(dx * dx + dy * dy)

        if (segmentLength < MIN_SEGMENT_LENGTH) {
            return null
        }

        // Estimate the limb thickness from its joint-to-joint length.
        val radius = max(
            MIN_LIMB_RADIUS,
            segmentLength * definition.widthRatio
        ).coerceAtMost(
            min(width, height) * MAX_RADIUS_RATIO
        )

        val left = floor(
            min(startX, endX) - radius - 2f
        ).toInt().coerceIn(0, width - 1)

        val top = floor(
            min(startY, endY) - radius - 2f
        ).toInt().coerceIn(0, height - 1)

        val right = ceil(
            max(startX, endX) + radius + 2f
        ).toInt().coerceIn(0, width - 1)

        val bottom = ceil(
            max(startY, endY) + radius + 2f
        ).toInt().coerceIn(0, height - 1)

        val regionWidth = right - left + 1
        val regionHeight = bottom - top + 1

        val sourcePixels = IntArray(
            regionWidth * regionHeight
        )

        val maskPixels = IntArray(
            regionWidth * regionHeight
        )

        foreground.getPixels(
            sourcePixels,
            0,
            regionWidth,
            left,
            top,
            regionWidth,
            regionHeight
        )

        mask.getPixels(
            maskPixels,
            0,
            regionWidth,
            left,
            top,
            regionWidth,
            regionHeight
        )

        val outputPixels = IntArray(
            regionWidth * regionHeight
        )

        val lengthSquared = dx * dx + dy * dy

        for (y in 0 until regionHeight) {
            for (x in 0 until regionWidth) {

                val index = y * regionWidth + x

                val sourceColor = sourcePixels[index]

                val sourceAlpha =
                    (sourceColor ushr 24) and 0xFF

                if (sourceAlpha == 0) continue

                val maskConfidence =
                    ((maskPixels[index] shr 16) and 0xFF) / 255f

                if (maskConfidence < MASK_THRESHOLD) {
                    continue
                }

                val imageX = left + x + 0.5f
                val imageY = top + y + 0.5f

                // Find the closest point on the limb segment.
                val projection = (
                    (imageX - startX) * dx +
                    (imageY - startY) * dy
                ) / lengthSquared

                val t = projection.coerceIn(0f, 1f)

                val closestX = startX + t * dx
                val closestY = startY + t * dy

                val distanceX = imageX - closestX
                val distanceY = imageY - closestY

                val distance = sqrt(
                    distanceX * distanceX +
                    distanceY * distanceY
                )

                if (distance > radius) continue

                // Soft edges reduce harsh cutout boundaries.
                val edgeAlpha = (
                    (radius - distance) / EDGE_FEATHER
                ).coerceIn(0f, 1f)

                val finalAlpha = (
                    sourceAlpha *
                    edgeAlpha *
                    confidence.coerceIn(0f, 1f)
                ).toInt().coerceIn(0, 255)

                if (finalAlpha == 0) continue

                outputPixels[index] =
                    (finalAlpha shl 24) or
                    (sourceColor and 0x00FFFFFF)
            }
        }

        val layerBitmap = Bitmap.createBitmap(
            regionWidth,
            regionHeight,
            Bitmap.Config.ARGB_8888
        )

        layerBitmap.setPixels(
            outputPixels,
            0,
            regionWidth,
            0,
            0,
            regionWidth,
            regionHeight
        )

        val pivot = if (definition.pivotAtStart) {
            start
        } else {
            end
        }

        return NikiLimbLayer(
            partId = definition.id,
            bitmap = layerBitmap,
            pivot = pivot,
            startJoint = start,
            endJoint = end,
            rotationDegrees = 0f,
            confidence = confidence,
            drawOrder = definition.drawOrder,
            isVisible = true
        )
    }

    private const val MIN_CONFIDENCE = 0.35f
    private const val MIN_SEGMENT_LENGTH = 8f
    private const val MIN_LIMB_RADIUS = 5f
    private const val MAX_RADIUS_RATIO = 0.12f
    private const val MASK_THRESHOLD = 0.10f
    private const val EDGE_FEATHER = 3f
}
