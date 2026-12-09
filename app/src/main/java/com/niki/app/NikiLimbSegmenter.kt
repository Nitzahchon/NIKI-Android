package com.niki.app

import android.graphics.Bitmap
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

/** Extracts pose-guided movable limb cutouts in original photograph coordinates. */
object NikiLimbSegmenter {
    private data class LimbDefinition(
        val id: String,
        val startName: String,
        val endName: String,
        val widthRatio: Float,
        val drawOrder: Int
    )

    private val definitions = listOf(
        LimbDefinition("left_upper_arm", "left_shoulder", "left_elbow", 0.22f, 30),
        LimbDefinition("left_lower_arm", "left_elbow", "left_wrist", 0.19f, 40),
        LimbDefinition("right_upper_arm", "right_shoulder", "right_elbow", 0.22f, 30),
        LimbDefinition("right_lower_arm", "right_elbow", "right_wrist", 0.19f, 40),
        LimbDefinition("left_upper_leg", "left_hip", "left_knee", 0.29f, 20),
        LimbDefinition("left_lower_leg", "left_knee", "left_ankle", 0.23f, 10),
        LimbDefinition("right_upper_leg", "right_hip", "right_knee", 0.29f, 20),
        LimbDefinition("right_lower_leg", "right_knee", "right_ankle", 0.23f, 10)
    )

    fun segment(
        segmentation: NikiPhotoSegmentationResult,
        pose: NikiPoseDetectionResult
    ): NikiBodyRigLayers {
        val foreground = segmentation.foregroundCutout
        val mask = segmentation.foregroundMask
        require(foreground.width == pose.imageWidth && foreground.height == pose.imageHeight) {
            "Pose and foreground image dimensions do not match."
        }
        require(mask.width == foreground.width && mask.height == foreground.height) {
            "Foreground mask dimensions do not match the cutout."
        }

        val found = mutableMapOf<String, NikiLimbLayer>()
        for (definition in definitions) {
            val start = pose.landmarks[definition.startName] ?: continue
            val end = pose.landmarks[definition.endName] ?: continue
            val confidence = min(
                pose.confidenceOf(definition.startName),
                pose.confidenceOf(definition.endName)
            )
            if (confidence < MIN_CONFIDENCE) continue
            extractLimb(foreground, mask, definition, start, end, confidence)
                ?.let { found[definition.id] = it }
        }
        return NikiBodyRigLayers(
            leftUpperArm = found["left_upper_arm"],
            leftLowerArm = found["left_lower_arm"],
            rightUpperArm = found["right_upper_arm"],
            rightLowerArm = found["right_lower_arm"],
            leftUpperLeg = found["left_upper_leg"],
            leftLowerLeg = found["left_lower_leg"],
            rightUpperLeg = found["right_upper_leg"],
            rightLowerLeg = found["right_lower_leg"]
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
        val sx = start.x.coerceIn(0f, 1f) * (width - 1)
        val sy = start.y.coerceIn(0f, 1f) * (height - 1)
        val ex = end.x.coerceIn(0f, 1f) * (width - 1)
        val ey = end.y.coerceIn(0f, 1f) * (height - 1)
        val dx = ex - sx
        val dy = ey - sy
        val length = sqrt(dx * dx + dy * dy)
        if (length < MIN_SEGMENT_LENGTH) return null

        // Wider upper-arm/thigh masks and rounded endpoint padding prevent
        // gaps at elbows, knees, shoulders and hips. The shared stationary
        // mask removes precisely the same pixels, so these are not duplicated.
        val radius = max(MIN_RADIUS, length * definition.widthRatio)
            .coerceAtMost(min(width, height) * MAX_RADIUS_RATIO)
        val pad = radius + max(3f, radius * ENDPOINT_PADDING_RATIO)
        val left = floor(min(sx, ex) - pad).toInt().coerceIn(0, width - 1)
        val top = floor(min(sy, ey) - pad).toInt().coerceIn(0, height - 1)
        val right = ceil(max(sx, ex) + pad).toInt().coerceIn(0, width - 1)
        val bottom = ceil(max(sy, ey) + pad).toInt().coerceIn(0, height - 1)
        val rw = right - left + 1
        val rh = bottom - top + 1
        val count = rw * rh
        val source = IntArray(count)
        val maskPixels = IntArray(count)
        val output = IntArray(count)
        foreground.getPixels(source, 0, rw, left, top, rw, rh)
        mask.getPixels(maskPixels, 0, rw, left, top, rw, rh)
        val lengthSquared = dx * dx + dy * dy
        val endpointPad = max(2f, radius * ENDPOINT_PADDING_RATIO)

        for (y in 0 until rh) for (x in 0 until rw) {
            val i = y * rw + x
            val color = source[i]
            val sourceAlpha = (color ushr 24) and 0xFF
            if (sourceAlpha == 0) continue
            val maskConfidence = ((maskPixels[i] ushr 16) and 0xFF) / 255f
            if (maskConfidence < MASK_THRESHOLD) continue

            val px = left + x + 0.5f
            val py = top + y + 0.5f
            val projection = ((px - sx) * dx + (py - sy) * dy) / lengthSquared
            val t = projection.coerceIn(-endpointPad / length, 1f + endpointPad / length)
            val cx = sx + t * dx
            val cy = sy + t * dy
            val ddx = px - cx
            val ddy = py - cy
            val distance = sqrt(ddx * ddx + ddy * ddy)
            if (distance > radius) continue

            val feather = ((radius - distance) / FEATHER_WIDTH).coerceIn(0f, 1f)
            val alpha = (sourceAlpha * feather).toInt().coerceIn(0, 255)
            if (alpha > 0) output[i] = (alpha shl 24) or (color and 0x00FFFFFF)
        }

        val bitmap = Bitmap.createBitmap(rw, rh, Bitmap.Config.ARGB_8888)
        bitmap.setPixels(output, 0, rw, 0, 0, rw, rh)
        return NikiLimbLayer(
            partId = definition.id,
            bitmap = bitmap,
            pivot = start,
            startJoint = start,
            endJoint = end,
            rotationDegrees = 0f,
            confidence = confidence,
            drawOrder = definition.drawOrder,
            isVisible = true,
            imageLeft = left,
            imageTop = top
        )
    }

    private const val MIN_CONFIDENCE = 0.35f
    private const val MIN_SEGMENT_LENGTH = 8f
    private const val MIN_RADIUS = 6f
    private const val MAX_RADIUS_RATIO = 0.14f
    private const val ENDPOINT_PADDING_RATIO = 0.45f
    private const val MASK_THRESHOLD = 0.10f
    private const val FEATHER_WIDTH = 2.5f
}
