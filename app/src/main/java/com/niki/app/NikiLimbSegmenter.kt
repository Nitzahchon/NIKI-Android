
package com.niki.app

import android.graphics.Bitmap
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

/**
 * Extracts separate arm and leg layers from the foreground cutout.
 *
 * Important:
 * Every foreground pixel is assigned to at most ONE limb.
 * This prevents overlapping limb images from being drawn repeatedly
 * and helps the renderer keep connected joints together.
 */
object NikiLimbSegmenter {

    private data class LimbDefinition(
        val id: String,
        val startName: String,
        val endName: String,
        val widthRatio: Float,
        val drawOrder: Int
    )

    private data class LimbCandidate(
        val definition: LimbDefinition,
        val start: NikiRigPoint,
        val end: NikiRigPoint,
        val confidence: Float,
        val startX: Float,
        val startY: Float,
        val endX: Float,
        val endY: Float,
        val dx: Float,
        val dy: Float,
        val lengthSquared: Float,
        val radius: Float,
        val left: Int,
        val top: Int,
        val right: Int,
        val bottom: Int
    )

    private val limbDefinitions = listOf(
        LimbDefinition(
            "left_upper_arm",
            "left_shoulder",
            "left_elbow",
            0.22f,
            30
        ),
        LimbDefinition(
            "left_lower_arm",
            "left_elbow",
            "left_wrist",
            0.19f,
            40
        ),
        LimbDefinition(
            "right_upper_arm",
            "right_shoulder",
            "right_elbow",
            0.22f,
            30
        ),
        LimbDefinition(
            "right_lower_arm",
            "right_elbow",
            "right_wrist",
            0.19f,
            40
        ),
        LimbDefinition(
            "left_upper_leg",
            "left_hip",
            "left_knee",
            0.29f,
            20
        ),
        LimbDefinition(
            "left_lower_leg",
            "left_knee",
            "left_ankle",
            0.23f,
            10
        ),
        LimbDefinition(
            "right_upper_leg",
            "right_hip",
            "right_knee",
            0.29f,
            20
        ),
        LimbDefinition(
            "right_lower_leg",
            "right_knee",
            "right_ankle",
            0.23f,
            10
        )
    )

    /**
     * Extracts all available limbs.
     *
     * Each pixel is assigned to the closest eligible limb.
     * No pixel can be copied into two different limb layers.
     */
    fun segment(
        segmentation: NikiPhotoSegmentationResult,
        pose: NikiPoseDetectionResult
    ): NikiBodyRigLayers {

        val foreground = segmentation.foregroundCutout
        val mask = segmentation.foregroundMask

        val width = foreground.width
        val height = foreground.height

        require(width > 0 && height > 0) {
            "Foreground image has invalid dimensions."
        }

        require(
            width == pose.imageWidth &&
                height == pose.imageHeight
        ) {
            "Pose and foreground image dimensions do not match."
        }

        require(
            mask.width == width &&
                mask.height == height
        ) {
            "Foreground mask dimensions do not match the cutout."
        }

        val candidates = mutableListOf<LimbCandidate>()

        for (definition in limbDefinitions) {

            val start = pose.landmarks[definition.startName]
                ?: continue

            val end = pose.landmarks[definition.endName]
                ?: continue

            val startConfidence =
                pose.confidenceOf(definition.startName)

            val endConfidence =
                pose.confidenceOf(definition.endName)

            if (
                startConfidence < MIN_CONFIDENCE ||
                endConfidence < MIN_CONFIDENCE
            ) {
                continue
            }

            val candidate = createCandidate(
                definition = definition,
                start = start,
                end = end,
                confidence = min(
                    startConfidence,
                    endConfidence
                ),
                width = width,
                height = height
            ) ?: continue

            candidates.add(candidate)
        }

        if (candidates.isEmpty()) {
            return NikiBodyRigLayers()
        }

        val pixelCount = width * height

        val sourcePixels = IntArray(pixelCount)
        val maskPixels = IntArray(pixelCount)

        foreground.getPixels(
            sourcePixels,
            0,
            width,
            0,
            0,
            width,
            height
        )

        mask.getPixels(
            maskPixels,
            0,
            width,
            0,
            0,
            width,
            height
        )

        /*
         * Owner map:
         * -1 means the pixel does not belong to a limb.
         * Other values identify the winning candidate.
         */
        val owner = IntArray(pixelCount) { -1 }

        /*
         * Lower score means the pixel is closer to the center
         * of that limb, relative to its radius.
         */
        val bestScore = FloatArray(pixelCount) {
            Float.POSITIVE_INFINITY
        }

        for (candidateIndex in candidates.indices) {

            val candidate = candidates[candidateIndex]

            for (y in candidate.top..candidate.bottom) {
                for (x in candidate.left..candidate.right) {

                    val index = y * width + x

                    val sourceColor = sourcePixels[index]

                    val sourceAlpha =
                        (sourceColor ushr 24) and 0xFF

                    if (sourceAlpha == 0) continue

                    val maskConfidence =
                        ((maskPixels[index] shr 16) and 0xFF) / 255f

                    if (maskConfidence < MASK_THRESHOLD) {
                        continue
                    }

                    val imageX = x + 0.5f
                    val imageY = y + 0.5f

                    val projection = (
                        (imageX - candidate.startX) *
                            candidate.dx +
                            (imageY - candidate.startY) *
                            candidate.dy
                        ) / candidate.lengthSquared

                    val t = projection.coerceIn(0f, 1f)

                    val closestX =
                        candidate.startX + t * candidate.dx

                    val closestY =
                        candidate.startY + t * candidate.dy

                    val distanceX = imageX - closestX
                    val distanceY = imageY - closestY

                    val distance = sqrt(
                        distanceX * distanceX +
                            distanceY * distanceY
                    )

                    if (distance > candidate.radius) {
                        continue
                    }

                    val score = distance / candidate.radius

                    /*
                     * Exclusive assignment:
                     * a pixel is retained only by its closest limb.
                     */
                    if (score < bestScore[index]) {
                        bestScore[index] = score
                        owner[index] = candidateIndex
                    }
                }
            }
        }

        val extracted = mutableMapOf<String, NikiLimbLayer>()

        for (candidateIndex in candidates.indices) {

            val candidate = candidates[candidateIndex]

            val layer = createLayer(
                candidate = candidate,
                candidateIndex = candidateIndex,
                owner = owner,
                sourcePixels = sourcePixels,
                width = width,
                height = height
            ) ?: continue

            extracted[candidate.definition.id] = layer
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

    private fun createCandidate(
        definition: LimbDefinition,
        start: NikiRigPoint,
        end: NikiRigPoint,
        confidence: Float,
        width: Int,
        height: Int
    ): LimbCandidate? {

        val startX = start.x.coerceIn(0f, 1f) * width
        val startY = start.y.coerceIn(0f, 1f) * height

        val endX = end.x.coerceIn(0f, 1f) * width
        val endY = end.y.coerceIn(0f, 1f) * height

        val dx = endX - startX
        val dy = endY - startY

        val lengthSquared = dx * dx + dy * dy
        val length = sqrt(lengthSquared)

        if (length < MIN_SEGMENT_LENGTH) {
            return null
        }

        val radius = max(
            MIN_LIMB_RADIUS,
            length * definition.widthRatio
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

        if (right < left || bottom < top) {
            return null
        }

        return LimbCandidate(
            definition = definition,
            start = start,
            end = end,
            confidence = confidence,
            startX = startX,
            startY = startY,
            endX = endX,
            endY = endY,
            dx = dx,
            dy = dy,
            lengthSquared = lengthSquared,
            radius = radius,
            left = left,
            top = top,
            right = right,
            bottom = bottom
        )
    }

    private fun createLayer(
        candidate: LimbCandidate,
        candidateIndex: Int,
        owner: IntArray,
        sourcePixels: IntArray,
        width: Int,
        height: Int
    ): NikiLimbLayer? {

        val left = candidate.left
        val top = candidate.top
        val right = candidate.right
        val bottom = candidate.bottom

        val regionWidth = right - left + 1
        val regionHeight = bottom - top + 1

        if (regionWidth <= 0 || regionHeight <= 0) {
            return null
        }

        val outputPixels = IntArray(
            regionWidth * regionHeight
        )

        var hasPixels = false

        for (localY in 0 until regionHeight) {
            for (localX in 0 until regionWidth) {

                val imageX = left + localX
                val imageY = top + localY

                val imageIndex = imageY * width + imageX

                if (owner[imageIndex] != candidateIndex) {
                    continue
                }

                val imageCenterX = imageX + 0.5f
                val imageCenterY = imageY + 0.5f

                val projection = (
                    (imageCenterX - candidate.startX) *
                        candidate.dx +
                        (imageCenterY - candidate.startY) *
                        candidate.dy
                    ) / candidate.lengthSquared

                val t = projection.coerceIn(0f, 1f)

                val closestX =
                    candidate.startX + t * candidate.dx

                val closestY =
                    candidate.startY + t * candidate.dy

                val distanceX = imageCenterX - closestX
                val distanceY = imageCenterY - closestY

                val distance = sqrt(
                    distanceX * distanceX +
                        distanceY * distanceY
                )

                val edgeAlpha = (
                    (candidate.radius - distance) /
                        EDGE_FEATHER
                    ).coerceIn(0f, 1f)

                val sourceColor = sourcePixels[imageIndex]

                val sourceAlpha =
                    (sourceColor ushr 24) and 0xFF

                val finalAlpha = (
                    sourceAlpha *
                        edgeAlpha *
                        candidate.confidence.coerceIn(0f, 1f)
                    ).toInt().coerceIn(0, 255)

                if (finalAlpha <= 0) {
                    continue
                }

                val outputIndex =
                    localY * regionWidth + localX

                outputPixels[outputIndex] =
                    (finalAlpha shl 24) or
                        (sourceColor and 0x00FFFFFF)

                hasPixels = true
            }
        }

        if (!hasPixels) {
            return null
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

        return NikiLimbLayer(
            partId = candidate.definition.id,
            bitmap = layerBitmap,
            pivot = candidate.start,
            startJoint = candidate.start,
            endJoint = candidate.end,
            rotationDegrees = 0f,
            confidence = candidate.confidence,
            drawOrder = candidate.definition.drawOrder,
            isVisible = true,
            imageLeft = left,
            imageTop = top
        )
    }

    private const val MIN_CONFIDENCE = 0.35f
    private const val MIN_SEGMENT_LENGTH = 8f
    private const val MIN_LIMB_RADIUS = 5f
    private const val MAX_RADIUS_RATIO = 0.12f
    private const val MASK_THRESHOLD = 0.10f
    private const val EDGE_FEATHER = 3f
}
