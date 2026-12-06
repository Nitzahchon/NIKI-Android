
package com.niki.app

import android.os.SystemClock
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.roundToInt
import kotlin.math.sin

/**
 * NIKI skeleton body motion panel.
 */
@Composable
fun NikiBodyMotionPanel() {
    val rig = remember { NikiCharacterRig.createHuman() }

    var selectedPresetId by remember {
        mutableStateOf("wave")
    }

    var isPlaying by remember {
        mutableStateOf(true)
    }

    var elapsedMs by remember {
        mutableLongStateOf(0L)
    }

    var speed by remember {
        mutableStateOf(1f)
    }

    var intensity by remember {
        mutableStateOf(1f)
    }

    LaunchedEffect(selectedPresetId) {
        elapsedMs = 0L
        isPlaying = true
    }

    LaunchedEffect(isPlaying) {
        if (isPlaying) {
            val startedAt =
                SystemClock.elapsedRealtime() - elapsedMs

            while (true) {
                elapsedMs =
                    SystemClock.elapsedRealtime() - startedAt
                delay(16L)
            }
        }
    }

    val pose = remember(
        rig,
        selectedPresetId,
        elapsedMs,
        speed,
        intensity
    ) {
        NikiRigMotionAdapter.evaluate(
            graph = rig,
            presetId = selectedPresetId,
            elapsedMs = elapsedMs,
            speed = speed,
            intensity = intensity
        ) ?: NikiRigMotionAdapter.apply(
            rig,
            NikiMotionEngine.evaluate(
                NikiMotionLibrary.presets.first(),
                elapsedMs,
                speed,
                intensity
            )
        )
    }

    LaunchedEffect(pose.finished) {
        if (pose.finished) isPlaying = false
    }

    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(7.dp)
    ) {
        Text(
            "BODY MOTION PREVIEW",
            color = Color(0xFFFFD54F),
            fontSize = 12.sp
        )

        NikiCharacterRenderer(
            pose = pose,
            modifier = Modifier
                .fillMaxWidth()
                .height(176.dp)
        )

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            NikiMotionLibrary.presets.forEach { preset ->
                FilterChip(
                    selected = selectedPresetId == preset.id,
                    onClick = {
                        selectedPresetId = preset.id
                    },
                    label = {
                        Text(
                            preset.title,
                            fontSize = 11.sp
                        )
                    }
                )
            }
        }

        Row(
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Button(
                onClick = {
                    if (isPlaying) {
                        isPlaying = false
                    } else {
                        if (pose.finished) elapsedMs = 0L
                        isPlaying = true
                    }
                },
                colors = ButtonDefaults.buttonColors(
                    containerColor = Color(0xFFE91E8C)
                )
            ) {
                Text(if (isPlaying) "Pause" else "Play")
            }

            OutlinedButton(
                onClick = {
                    elapsedMs = 0L
                    isPlaying = false
                }
            ) {
                Text("Reset")
            }
        }

        Text(
            "Speed ${(speed * 100).toInt()}%",
            color = Color.White,
            fontSize = 12.sp
        )

        Slider(
            value = speed,
            onValueChange = { speed = it },
            valueRange = 0.5f..2f
        )

        Text(
            "Intensity ${(intensity * 100).toInt()}%",
            color = Color.White,
            fontSize = 12.sp
        )

        Slider(
            value = intensity,
            onValueChange = { intensity = it },
            valueRange = 0.25f..1.5f
        )
    }
}

/**
 * Photographic character renderer.
 *
 * Draws the reconstructed background first.
 * Keeps the central character region stationary.
 * Animates extracted body-part images independently.
 */
@Composable
fun NikiPhotoCharacterRenderer(
    project: NikiPhotoRigProject,
    modifier: Modifier = Modifier,
    selectedMotion: String = "idle",
    elapsedMs: Long = 0L,
    speed: Float = 1f,
    intensity: Float = 1f,
    showControls: Boolean = true,
    onMotionChange: (String) -> Unit = {},
    onPlayingChange: (Boolean) -> Unit = {},
    isPlaying: Boolean = true,
    onReset: () -> Unit = {},
    onSpeedChange: (Float) -> Unit = {},
    onIntensityChange: (Float) -> Unit = {}
) {

    // Pose detection currently produces one full-body pose. Use the character
    // to which AutoRig attached that pose, rather than mixing layers from faces
    // that do not share the same skeleton.
    val person = remember(project.people, project.selectedCharacterId) {
        project.people.firstOrNull { it.id == project.selectedCharacterId }
            ?.takeIf { it.characterRig?.limbLayers?.allLayers?.isNotEmpty() == true }
            ?: project.people.firstOrNull {
                it.characterRig?.limbLayers?.allLayers?.isNotEmpty() == true
            }
    }

    val bodyLayers = remember(person) {
        person?.characterRig?.limbLayers?.allLayers
            .orEmpty()
            .filter { it.isVisible && !it.bitmap.isRecycled }
            .sortedBy { it.drawOrder }
    }

    var backgroundBitmap by remember(project.projectId) {
        mutableStateOf(project.reconstructedBackground)
    }

    LaunchedEffect(project.projectId, bodyLayers) {
        backgroundBitmap = project.reconstructedBackground

        if (
            backgroundBitmap == null &&
            project.sourceImage != null &&
            bodyLayers.isNotEmpty()
        ) {
            backgroundBitmap = withContext(Dispatchers.Default) {
                try {
                    NikiBackgroundReconstructor.reconstruct(
                        source = project.sourceImage!!,
                        layers = NikiBodyRigLayers(
                            leftUpperArm = bodyLayers.find {
                                it.partId == "left_upper_arm"
                            },
                            leftLowerArm = bodyLayers.find {
                                it.partId == "left_lower_arm"
                            },
                            rightUpperArm = bodyLayers.find {
                                it.partId == "right_upper_arm"
                            },
                            rightLowerArm = bodyLayers.find {
                                it.partId == "right_lower_arm"
                            },
                            leftUpperLeg = bodyLayers.find {
                                it.partId == "left_upper_leg"
                            },
                            leftLowerLeg = bodyLayers.find {
                                it.partId == "left_lower_leg"
                            },
                            rightUpperLeg = bodyLayers.find {
                                it.partId == "right_upper_leg"
                            },
                            rightLowerLeg = bodyLayers.find {
                                it.partId == "right_lower_leg"
                            },
                            head = bodyLayers.find {
                                it.partId == "head"
                            },
                            torso = bodyLayers.find {
                                it.partId == "torso"
                            }
                        )
                    )
                } catch (_: Exception) {
                    null
                }
            }
        }
    }

    val cutout = project.foregroundCutout
        ?.takeUnless { it.isRecycled }

    val background = backgroundBitmap
        ?.takeUnless { it.isRecycled }

    val cutoutImage = remember(cutout) {
        cutout?.asImageBitmap()
    }

    val backgroundImage = remember(background) {
        background?.asImageBitmap()
    }

    val layerImages = remember(bodyLayers) {
        bodyLayers.mapNotNull { layer ->
            if (layer.bitmap.isRecycled) {
                null
            } else {
                layer to layer.bitmap.asImageBitmap()
            }
        }
    }

    val motionIntensity = intensity.coerceIn(0f, 1.5f)
    val phase = (
        elapsedMs.toFloat() * speed.coerceIn(0.25f, 2.5f) / 4000f
    ) % 1f

    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        if (showControls) {
            Text(
                "NIKI PHOTO ANIMATION",
                color = Color(0xFFFFD54F),
                fontSize = 13.sp
            )
        }

        Canvas(
            modifier = if (showControls) {
                Modifier.fillMaxWidth().height(330.dp)
                    .background(Color(0xFF171717), RoundedCornerShape(12.dp))
            } else {
                Modifier.weight(1f).fillMaxWidth()
                    .background(Color(0xFF171717), RoundedCornerShape(12.dp))
            }
        ) {
            val sourceWidth =
                project.sourceWidth.coerceAtLeast(1)

            val sourceHeight =
                project.sourceHeight.coerceAtLeast(1)

            val scale = minOf(
                size.width / sourceWidth,
                size.height / sourceHeight
            )

            val renderedWidth = sourceWidth * scale
            val renderedHeight = sourceHeight * scale

            val offsetX =
                (size.width - renderedWidth) / 2f

            val offsetY =
                (size.height - renderedHeight) / 2f

            val destinationOffset = IntOffset(
                offsetX.roundToInt(),
                offsetY.roundToInt()
            )

            val destinationSize = IntSize(
                renderedWidth.roundToInt().coerceAtLeast(1),
                renderedHeight.roundToInt().coerceAtLeast(1)
            )

            // Draw stationary background first.
            if (backgroundImage != null) {
                drawImage(
                    image = backgroundImage,
                    dstOffset = destinationOffset,
                    dstSize = destinationSize
                )
            }

            if (layerImages.isEmpty()) {
                // Never move the entire photograph as a fallback.
                if (cutoutImage != null) {
                    drawImage(
                        image = cutoutImage,
                        dstOffset = destinationOffset,
                        dstSize = destinationSize
                    )
                }
            } else {
                // Keep the head and torso stationary.
                if (cutoutImage != null) {
                    val corePath = Path()

                    person?.normalizedFaceBounds
                        ?.takeIf { it.size >= 4 }
                        ?.let { bounds ->
                            val left =
                                offsetX + bounds[0] *
                                    sourceWidth * scale

                            val top =
                                offsetY + bounds[1] *
                                    sourceHeight * scale

                            val right =
                                offsetX + bounds[2] *
                                    sourceWidth * scale

                            val bottom =
                                offsetY + bounds[3] *
                                    sourceHeight * scale

                            val expandX =
                                (right - left) * 0.12f

                            val expandY =
                                (bottom - top) * 0.12f

                            corePath.addRect(
                                Rect(
                                    left - expandX,
                                    top - expandY,
                                    right + expandX,
                                    bottom + expandY
                                )
                            )
                        }

                    val landmarks = person
                        ?.characterRig
                        ?.poseDetection
                        ?.landmarks

                    val ls = landmarks?.get("left_shoulder")
                    val rs = landmarks?.get("right_shoulder")
                    val lh = landmarks?.get("left_hip")
                    val rh = landmarks?.get("right_hip")

                    if (
                        ls != null && rs != null &&
                        lh != null && rh != null
                    ) {
                        fun imagePoint(p: NikiRigPoint) =
                            Offset(
                                offsetX + p.x *
                                    sourceWidth * scale,
                                offsetY + p.y *
                                    sourceHeight * scale
                            )

                        val leftShoulder = imagePoint(ls)
                        val rightShoulder = imagePoint(rs)
                        val leftHip = imagePoint(lh)
                        val rightHip = imagePoint(rh)

                        val shoulderCenter =
                            (leftShoulder.x + rightShoulder.x) / 2f

                        val hipCenter =
                            (leftHip.x + rightHip.x) / 2f

                        val shoulderHalf =
                            abs(
                                rightShoulder.x - leftShoulder.x
                            ) * 0.62f

                        val hipHalf =
                            abs(rightHip.x - leftHip.x) * 0.62f

                        corePath.moveTo(
                            shoulderCenter - shoulderHalf,
                            leftShoulder.y
                        )

                        corePath.lineTo(
                            shoulderCenter + shoulderHalf,
                            rightShoulder.y
                        )

                        corePath.lineTo(
                            hipCenter + hipHalf,
                            rightHip.y
                        )

                        corePath.lineTo(
                            hipCenter - hipHalf,
                            leftHip.y
                        )

                        corePath.close()
                    }

                    if (!corePath.isEmpty) {
                        clipPath(corePath) {
                            drawImage(
                                image = cutoutImage,
                                dstOffset = destinationOffset,
                                dstSize = destinationSize
                            )
                        }
                    }
                }

                // Every lower limb is drawn inside its upper-limb transform.
                // Therefore the elbow/knee follows the shoulder/hip instead of
                // remaining at its original photograph coordinate.
                fun imagePoint(point: NikiRigPoint): Offset = Offset(
                    offsetX + point.x.coerceIn(0f, 1f) * sourceWidth * scale,
                    offsetY + point.y.coerceIn(0f, 1f) * sourceHeight * scale
                )

                fun restAngle(layer: NikiLimbLayer): Float {
                    val dx = (layer.endJoint.x - layer.startJoint.x) * sourceWidth
                    val dy = (layer.endJoint.y - layer.startJoint.y) * sourceHeight
                    return atan2(dy, dx) * 180f / PI.toFloat()
                }

                fun angleDelta(target: Float, current: Float): Float {
                    var delta = (target - current) % 360f
                    if (delta > 180f) delta -= 360f
                    if (delta < -180f) delta += 360f
                    return delta
                }

                fun drawPart(partId: String) {
                    val entry = layerImages.firstOrNull {
                        it.first.partId == partId
                    } ?: return
                    val (layer, image) = entry
                    val layerOffset = IntOffset(
                        (offsetX + layer.imageLeft * scale).roundToInt(),
                        (offsetY + layer.imageTop * scale).roundToInt()
                    )
                    val layerSize = IntSize(
                        (layer.bitmap.width * scale).roundToInt().coerceAtLeast(1),
                        (layer.bitmap.height * scale).roundToInt().coerceAtLeast(1)
                    )
                    drawImage(
                        image = image,
                        dstOffset = layerOffset,
                        dstSize = layerSize
                    )
                }

                fun drawChain(
                    upperId: String,
                    lowerId: String,
                    upperDelta: Float,
                    lowerDelta: Float
                ) {
                    val upper = bodyLayers.firstOrNull { it.partId == upperId }
                    val lower = bodyLayers.firstOrNull { it.partId == lowerId }

                    if (upper == null) {
                        if (lower != null) {
                            rotate(
                                degrees = lower.rotationDegrees + lowerDelta,
                                pivot = imagePoint(lower.pivot)
                            ) { drawPart(lowerId) }
                        }
                        return
                    }

                    rotate(
                        degrees = upper.rotationDegrees + upperDelta,
                        pivot = imagePoint(upper.pivot)
                    ) {
                        drawPart(upperId)

                        if (lower != null) {
                            // This pivot is transformed by the parent rotation.
                            // The lower limb is therefore attached to the moving elbow/knee.
                            rotate(
                                degrees = lower.rotationDegrees + lowerDelta,
                                pivot = imagePoint(lower.pivot)
                            ) {
                                drawPart(lowerId)
                            }
                        }
                    }
                }

                val wave = sin(phase * 2f * PI.toFloat())
                val oppositeWave = -wave
                val rightUpper = bodyLayers.firstOrNull {
                    it.partId == "right_upper_arm"
                }
                val leftUpper = bodyLayers.firstOrNull {
                    it.partId == "left_upper_arm"
                }

                when (selectedMotion) {
                    "wave" -> {
                        // Raise one complete arm, then bend and oscillate the
                        // forearm at the elbow to create a visible hand-wave.
                        val useRight = rightUpper != null
                        val upper = if (useRight) rightUpper else leftUpper
                        val side = if (useRight) "right" else "left"
                        if (upper != null) {
                            val lower = bodyLayers.firstOrNull {
                                it.partId == "${side}_lower_arm"
                            }
                            val upperTarget = if (useRight) -58f else -122f
                            val lowerTarget = if (useRight) -105f else -75f
                            val upperDelta = (angleDelta(upperTarget, restAngle(upper)) + wave * 4f) * motionIntensity
                            val lowerDelta = if (lower != null) {
                                angleDelta(lowerTarget + wave * 18f, restAngle(lower) + upperDelta) * motionIntensity
                            } else 0f
                            drawChain(
                                "${side}_upper_arm",
                                "${side}_lower_arm",
                                upperDelta,
                                lowerDelta
                            )
                        }
                        // Keep the opposite arm quiet and both legs stationary.
                        if (useRight) {
                            drawChain("left_upper_arm", "left_lower_arm", 0f, 0f)
                        } else {
                            drawChain("right_upper_arm", "right_lower_arm", 0f, 0f)
                        }
                        drawChain("left_upper_leg", "left_lower_leg", 0f, 0f)
                        drawChain("right_upper_leg", "right_lower_leg", 0f, 0f)
                    }

                    "point" -> {
                        // Extend the selected right arm horizontally. If that
                        // layer is unavailable, use the left arm instead.
                        val useRight = rightUpper != null
                        val upper = if (useRight) rightUpper else leftUpper
                        val side = if (useRight) "right" else "left"
                        if (upper != null) {
                            val lower = bodyLayers.firstOrNull {
                                it.partId == "${side}_lower_arm"
                            }
                            val target = if (useRight) -4f else 184f
                            val upperDelta = angleDelta(target, restAngle(upper)) * motionIntensity
                            val lowerTarget = target + if (useRight) 7f else -7f
                            val lowerDelta = if (lower != null) {
                                angleDelta(lowerTarget, restAngle(lower) + upperDelta) * motionIntensity
                            } else 0f
                            drawChain(
                                "${side}_upper_arm",
                                "${side}_lower_arm",
                                upperDelta,
                                lowerDelta
                            )
                        }
                        if (useRight) {
                            drawChain("left_upper_arm", "left_lower_arm", 0f, 0f)
                        } else {
                            drawChain("right_upper_arm", "right_lower_arm", 0f, 0f)
                        }
                        drawChain("left_upper_leg", "left_lower_leg", 0f, 0f)
                        drawChain("right_upper_leg", "right_lower_leg", 0f, 0f)
                    }

                    "walk" -> {
                        val leftArm = 22f * wave * motionIntensity
                        val rightArm = 22f * oppositeWave * motionIntensity
                        val leftLeg = 27f * oppositeWave * motionIntensity
                        val rightLeg = 27f * wave * motionIntensity
                        drawChain("left_upper_arm", "left_lower_arm", leftArm, -leftArm * 0.35f)
                        drawChain("right_upper_arm", "right_lower_arm", rightArm, -rightArm * 0.35f)
                        drawChain("left_upper_leg", "left_lower_leg", leftLeg, (-leftLeg).coerceAtLeast(0f) * 0.65f)
                        drawChain("right_upper_leg", "right_lower_leg", rightLeg, (-rightLeg).coerceAtLeast(0f) * 0.65f)
                    }

                    else -> {
                        drawChain("left_upper_arm", "left_lower_arm", 0f, 0f)
                        drawChain("right_upper_arm", "right_lower_arm", 0f, 0f)
                        drawChain("left_upper_leg", "left_lower_leg", 0f, 0f)
                        drawChain("right_upper_leg", "right_lower_leg", 0f, 0f)
                    }
                }

            }
        }

        if (showControls) {
        Text(
            if (layerImages.isEmpty()) {
                "Independent body layers were not detected. Try another full-body photograph."
            } else {
                "${layerImages.size} independent body layers detected"
            },
            color = Color.LightGray,
            fontSize = 11.sp
        )

        Text(
            "MOTION OPTIONS",
            color = Color(0xFFFFD54F),
            fontSize = 12.sp
        )

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            listOf(
                "idle",
                "wave",
                "walk",
                "nod",
                "point"
            ).forEach { preset ->
                FilterChip(
                    selected = selectedMotion == preset,
                    onClick = {
                        onMotionChange(preset)
                    },
                    label = {
                        Text(
                            preset.replaceFirstChar {
                                it.uppercase()
                            },
                            fontSize = 11.sp
                        )
                    }
                )
            }
        }

        Row(
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Button(
                onClick = {
                    onPlayingChange(!isPlaying)
                },
                colors = ButtonDefaults.buttonColors(
                    containerColor = Color(0xFFE91E8C)
                )
            ) {
                Text(if (isPlaying) "Pause" else "Play")
            }

            OutlinedButton(
                onClick = {
                    onReset()
                }
            ) {
                Text("Reset")
            }
        }

        Text(
            "Speed ${(speed * 100).toInt()}%",
            color = Color.White,
            fontSize = 12.sp
        )

        Slider(
            value = speed,
            onValueChange = onSpeedChange,
            valueRange = 0.5f..2f
        )

        Text(
            "Intensity ${(intensity * 100).toInt()}%",
            color = Color.White,
            fontSize = 12.sp
        )

        Slider(
            value = intensity,
            onValueChange = onIntensityChange,
            valueRange = 0.25f..1.5f
        )
        }
    }
}

/**
 * Existing skeleton renderer retained for compatibility.
 */
@Composable
fun NikiCharacterRenderer(
    pose: NikiRigPose,
    modifier: Modifier = Modifier
) {
    Canvas(
        modifier = modifier
            .background(
                Color(0xFF101010),
                RoundedCornerShape(12.dp)
            )
            .padding(4.dp)
    ) {
        val world = NikiCharacterRig.worldTransforms(pose.graph)

        val scale = minOf(
            size.width / 250f,
            size.height / 380f
        )

        val originX = size.width / 2f

        val originY = size.height * 0.46f +
            pose.rootYOffset * scale

        fun point(x: Float, y: Float) =
            Offset(
                originX + x * scale,
                originY + y * scale
            )

        val limbColor = Color(0xFFFFD54F)
        val jointColor = Color(0xFFE91E8C)

        val lineWidth =
            (7f * scale).coerceIn(3f, 8f)

        fun segment(id: String) {
            val bone = world[id] ?: return

            drawLine(
                color = limbColor,
                start = point(bone.startX, bone.startY),
                end = point(bone.endX, bone.endY),
                strokeWidth = lineWidth,
                cap = StrokeCap.Round
            )

            drawCircle(
                color = jointColor,
                radius = (4.5f * scale).coerceIn(2.5f, 5f),
                center = point(bone.startX, bone.startY)
            )

            drawCircle(
                color = jointColor,
                radius = (4.5f * scale).coerceIn(2.5f, 5f),
                center = point(bone.endX, bone.endY)
            )
        }

        val leftShoulder = world["left_upper_arm"]?.let {
            point(it.startX, it.startY)
        }

        val rightShoulder = world["right_upper_arm"]?.let {
            point(it.startX, it.startY)
        }

        if (leftShoulder != null && rightShoulder != null) {
            drawLine(
                limbColor,
                leftShoulder,
                rightShoulder,
                lineWidth,
                cap = StrokeCap.Round
            )
        }

        val leftHip = world["left_thigh"]?.let {
            point(it.startX, it.startY)
        }

        val rightHip = world["right_thigh"]?.let {
            point(it.startX, it.startY)
        }

        if (leftHip != null && rightHip != null) {
            drawLine(
                limbColor,
                leftHip,
                rightHip,
                lineWidth,
                cap = StrokeCap.Round
            )
        }

        listOf(
            "torso",
            "left_upper_arm",
            "left_forearm",
            "left_hand",
            "right_upper_arm",
            "right_forearm",
            "right_hand",
            "left_thigh",
            "left_shin",
            "left_foot",
            "right_thigh",
            "right_shin",
            "right_foot"
        ).forEach(::segment)

        world["head"]?.let { head ->
            val center = point(
                (head.startX + head.endX) / 2f,
                (head.startY + head.endY) / 2f
            )

            drawCircle(
                color = limbColor,
                radius = 19f * scale,
                center = center,
                style = Stroke(width = lineWidth)
            )

            drawCircle(
                color = jointColor,
                radius = 3f * scale,
                center = point(head.startX, head.startY)
            )
        }
    }
}
