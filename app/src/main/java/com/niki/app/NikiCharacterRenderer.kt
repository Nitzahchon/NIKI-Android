
package com.niki.app

import android.os.SystemClock
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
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
import androidx.compose.runtime.setValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Paint
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import kotlin.math.PI
import kotlin.math.roundToInt
import kotlin.math.sin

/**
 * Shared photographic motion state.
 * Main preview and Body Motion controls use the same instance.
 */
class NikiPhotoMotionState {
    var selectedMotion by mutableStateOf("idle")
    var isPlaying by mutableStateOf(true)
    var elapsedMs by mutableLongStateOf(0L)
    var speed by mutableStateOf(1f)
    var intensity by mutableStateOf(1f)
}

/**
 * Photographic character renderer.
 *
 * The original photograph remains visible until a reconstructed
 * background is available. Once available, the stationary character
 * cutout has the extracted limb pixels removed using their alpha masks.
 */
@Composable
fun NikiPhotoCharacterRenderer(
    project: NikiPhotoRigProject,
    motionState: NikiPhotoMotionState,
    modifier: Modifier = Modifier,
    showControls: Boolean = false
) {
    val bodyLayers = remember(project.people) {
        project.people
            .mapNotNull { it.characterRig?.limbLayers }
            .flatMap { it.allLayers }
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

    LaunchedEffect(motionState.isPlaying) {
        if (motionState.isPlaying) {
            val startedAt =
                SystemClock.elapsedRealtime() - motionState.elapsedMs

            while (true) {
                motionState.elapsedMs =
                    SystemClock.elapsedRealtime() - startedAt
                delay(16L)
            }
        }
    }

    val source = project.sourceImage
        ?.takeUnless { it.isRecycled }

    val cutout = project.foregroundCutout
        ?.takeUnless { it.isRecycled }

    val background = backgroundBitmap
        ?.takeUnless { it.isRecycled }

    val sourceImage = remember(source) {
        source?.asImageBitmap()
    }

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

    val canAnimate =
        backgroundImage != null &&
        cutoutImage != null &&
        layerImages.isNotEmpty()

    val phase = (
        motionState.elapsedMs.toFloat() *
            motionState.speed.coerceIn(0.5f, 2f) /
            4000f
        ) % 1f

    if (showControls) {
        Column(
            modifier = modifier.fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            PhotoMotionCanvas(
                project = project,
                sourceImage = sourceImage,
                cutoutImage = cutoutImage,
                backgroundImage = backgroundImage,
                layerImages = layerImages,
                phase = phase,
                selectedMotion = motionState.selectedMotion,
                intensity = motionState.intensity,
                canAnimate = canAnimate,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(330.dp)
            )

            NikiPhotoMotionControls(
                state = motionState,
                layerCount = layerImages.size,
                canAnimate = canAnimate
            )
        }
    } else {
        PhotoMotionCanvas(
            project = project,
            sourceImage = sourceImage,
            cutoutImage = cutoutImage,
            backgroundImage = backgroundImage,
            layerImages = layerImages,
            phase = phase,
            selectedMotion = motionState.selectedMotion,
            intensity = motionState.intensity,
            canAnimate = canAnimate,
            modifier = modifier.fillMaxSize()
        )
    }
}

/**
 * The actual photographic preview.
 */
@Composable
private fun PhotoMotionCanvas(
    project: NikiPhotoRigProject,
    sourceImage: androidx.compose.ui.graphics.ImageBitmap?,
    cutoutImage: androidx.compose.ui.graphics.ImageBitmap?,
    backgroundImage: androidx.compose.ui.graphics.ImageBitmap?,

    // Corrected: use the actual model type from NikiPhotoRigModels.kt.
    layerImages: List<Pair<NikiLimbLayer, androidx.compose.ui.graphics.ImageBitmap>>,

    phase: Float,
    selectedMotion: String,
    intensity: Float,
    canAnimate: Boolean,
    modifier: Modifier
) {
    Canvas(
        modifier = modifier.background(Color(0xFF171717))
    ) {
        val sourceWidth = project.sourceWidth.coerceAtLeast(1)
        val sourceHeight = project.sourceHeight.coerceAtLeast(1)

        val scale = minOf(
            size.width / sourceWidth,
            size.height / sourceHeight
        )

        val renderedWidth = sourceWidth * scale
        val renderedHeight = sourceHeight * scale

        val offsetX = (size.width - renderedWidth) / 2f
        val offsetY = (size.height - renderedHeight) / 2f

        val destinationOffset = IntOffset(
            offsetX.roundToInt(),
            offsetY.roundToInt()
        )

        val destinationSize = IntSize(
            renderedWidth.roundToInt().coerceAtLeast(1),
            renderedHeight.roundToInt().coerceAtLeast(1)
        )

        // Without a reconstructed background, keep the original photo.
        if (!canAnimate) {
            val fallback = sourceImage ?: cutoutImage

            if (fallback != null) {
                drawImage(
                    image = fallback,
                    dstOffset = destinationOffset,
                    dstSize = destinationSize
                )
            }

            return@Canvas
        }

        // 1. Draw the stationary reconstructed background.
        drawImage(
            image = backgroundImage!!,
            dstOffset = destinationOffset,
            dstSize = destinationSize
        )

        // 2. Draw the complete character cutout into a layer.
        // 3. Remove extracted limb pixels using their alpha masks.
        drawContext.canvas.saveLayer(
            Rect(Offset.Zero, size),
            Paint()
        )

        drawImage(
            image = cutoutImage!!,
            dstOffset = destinationOffset,
            dstSize = destinationSize
        )

        layerImages.forEach { (layer, image) ->
            val layerOffset = IntOffset(
                (offsetX + layer.imageLeft * scale).roundToInt(),
                (offsetY + layer.imageTop * scale).roundToInt()
            )

            val layerSize = IntSize(
                (layer.bitmap.width * scale)
                    .roundToInt().coerceAtLeast(1),
                (layer.bitmap.height * scale)
                    .roundToInt().coerceAtLeast(1)
            )

            // DstOut removes only pixels covered by the layer alpha.
            drawImage(
                image = image,
                dstOffset = layerOffset,
                dstSize = layerSize,
                blendMode = BlendMode.DstOut
            )
        }

        drawContext.canvas.restore()

        // 4. Draw each extracted part independently.
        layerImages.forEach { (layer, image) ->
            val angle = photoMotionAngle(
                partId = layer.partId,
                phase = phase,
                preset = selectedMotion
            ) * intensity

            val pivot = Offset(
                offsetX +
                    layer.pivot.x.coerceIn(0f, 1f) *
                    sourceWidth * scale,
                offsetY +
                    layer.pivot.y.coerceIn(0f, 1f) *
                    sourceHeight * scale
            )

            val layerOffset = IntOffset(
                (offsetX + layer.imageLeft * scale).roundToInt(),
                (offsetY + layer.imageTop * scale).roundToInt()
            )

            val layerSize = IntSize(
                (layer.bitmap.width * scale)
                    .roundToInt().coerceAtLeast(1),
                (layer.bitmap.height * scale)
                    .roundToInt().coerceAtLeast(1)
            )

            rotate(
                degrees = layer.rotationDegrees + angle,
                pivot = pivot
            ) {
                drawImage(
                    image = image,
                    dstOffset = layerOffset,
                    dstSize = layerSize
                )
            }
        }
    }
}

/**
 * Motion controls are separate from the preview but share its state.
 */
@Composable
fun NikiPhotoMotionControls(
    state: NikiPhotoMotionState,
    layerCount: Int,
    canAnimate: Boolean
) {
    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(7.dp)
    ) {
        Text(
            if (canAnimate) {
                "$layerCount independent body layers ready"
            } else {
                "Preparing the character and background. The original photo is being preserved."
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
                    selected = state.selectedMotion == preset,
                    onClick = {
                        state.selectedMotion = preset
                        state.elapsedMs = 0L
                        state.isPlaying = true
                    },
                    label = {
                        Text(
                            preset.replaceFirstChar { it.uppercase() },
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
                    state.isPlaying = !state.isPlaying
                },
                enabled = canAnimate,
                colors = ButtonDefaults.buttonColors(
                    containerColor = Color(0xFFE91E8C)
                )
            ) {
                Text(if (state.isPlaying) "Pause" else "Play")
            }

            OutlinedButton(
                onClick = {
                    state.elapsedMs = 0L
                    state.isPlaying = false
                }
            ) {
                Text("Reset")
            }
        }

        Text(
            "Speed ${(state.speed * 100).toInt()}%",
            color = Color.White,
            fontSize = 12.sp
        )

        Slider(
            value = state.speed,
            onValueChange = { state.speed = it },
            valueRange = 0.5f..2f
        )

        Text(
            "Intensity ${(state.intensity * 100).toInt()}%",
            color = Color.White,
            fontSize = 12.sp
        )

        Slider(
            value = state.intensity,
            onValueChange = { state.intensity = it },
            valueRange = 0.25f..1.5f
        )
    }
}

private fun photoMotionAngle(
    partId: String,
    phase: Float,
    preset: String
): Float {
    val wave = sin(phase * 2f * PI.toFloat())
    val alternate = sin(
        phase * 2f * PI.toFloat() + PI.toFloat()
    )

    return when (preset) {
        "wave" -> when (partId) {
            "right_upper_arm" -> -32f + wave * 13f
            "right_lower_arm" -> -48f + wave * 20f
            "left_upper_arm" -> wave * 3f
            "left_lower_arm" -> wave * 4f
            else -> 0f
        }

        "walk" -> when (partId) {
            "left_upper_arm" -> wave * 17f
            "right_upper_arm" -> alternate * 17f
            "left_lower_arm" -> wave * 9f
            "right_lower_arm" -> alternate * 9f
            "left_upper_leg" -> alternate * 19f
            "right_upper_leg" -> wave * 19f
            "left_lower_leg" ->
                (-wave).coerceAtLeast(0f) * 16f
            "right_lower_leg" ->
                (-alternate).coerceAtLeast(0f) * 16f
            else -> 0f
        }

        "nod" -> when (partId) {
            "head" -> wave * 12f
            else -> 0f
        }

        "point" -> when (partId) {
            "right_upper_arm" -> -65f + wave * 3f
            "right_lower_arm" -> -12f + wave * 3f
            else -> 0f
        }

        else -> 0f
    }
}

/**
 * Existing skeleton renderer retained for compatibility.
 */
@Composable
fun NikiBodyMotionPanel() {
    val rig = remember { NikiCharacterRig.createHuman() }

    var selectedPresetId by remember { mutableStateOf("wave") }
    var isPlaying by remember { mutableStateOf(true) }
    var elapsedMs by remember { mutableLongStateOf(0L) }
    var speed by remember { mutableStateOf(1f) }
    var intensity by remember { mutableStateOf(1f) }

    LaunchedEffect(selectedPresetId) {
        elapsedMs = 0L
        isPlaying = true
    }

    LaunchedEffect(isPlaying) {
        if (isPlaying) {
            val startedAt = SystemClock.elapsedRealtime() - elapsedMs
            while (true) {
                elapsedMs = SystemClock.elapsedRealtime() - startedAt
                delay(16L)
            }
        }
    }

    val pose = remember(
        rig, selectedPresetId, elapsedMs, speed, intensity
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
        Text("BODY MOTION PREVIEW", color = Color(0xFFFFD54F), fontSize = 12.sp)

        NikiCharacterRenderer(
            pose = pose,
            modifier = Modifier.fillMaxWidth().height(176.dp)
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
                    onClick = { selectedPresetId = preset.id },
                    label = { Text(preset.title, fontSize = 11.sp) }
                )
            }
        }

        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(
                onClick = {
                    if (isPlaying) isPlaying = false
                    else {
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

        Text("Speed ${(speed * 100).toInt()}%", color = Color.White, fontSize = 12.sp)
        Slider(value = speed, onValueChange = { speed = it }, valueRange = 0.5f..2f)

        Text("Intensity ${(intensity * 100).toInt()}%", color = Color.White, fontSize = 12.sp)
        Slider(value = intensity, onValueChange = { intensity = it }, valueRange = 0.25f..1.5f)
    }
}

@Composable
fun NikiCharacterRenderer(
    pose: NikiRigPose,
    modifier: Modifier = Modifier
) {
    Canvas(
        modifier = modifier
            .background(Color(0xFF101010), RoundedCornerShape(12.dp))
            .then(Modifier)
    ) {
        val world = NikiCharacterRig.worldTransforms(pose.graph)

        val scale = minOf(size.width / 250f, size.height / 380f)
        val originX = size.width / 2f
        val originY = size.height * 0.46f + pose.rootYOffset * scale

        fun point(x: Float, y: Float) =
            Offset(originX + x * scale, originY + y * scale)

        val limbColor = Color(0xFFFFD54F)
        val jointColor = Color(0xFFE91E8C)
        val lineWidth = (7f * scale).coerceIn(3f, 8f)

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
            drawLine(limbColor, leftShoulder, rightShoulder, lineWidth, cap = StrokeCap.Round)
        }

        val leftHip = world["left_thigh"]?.let {
            point(it.startX, it.startY)
        }
        val rightHip = world["right_thigh"]?.let {
            point(it.startX, it.startY)
        }

        if (leftHip != null && rightHip != null) {
            drawLine(limbColor, leftHip, rightHip, lineWidth, cap = StrokeCap.Round)
        }

        listOf(
            "torso",
            "left_upper_arm", "left_forearm", "left_hand",
            "right_upper_arm", "right_forearm", "right_hand",
            "left_thigh", "left_shin", "left_foot",
            "right_thigh", "right_shin", "right_foot"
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
                style = androidx.compose.ui.graphics.drawscope.Stroke(
                    width = lineWidth
                )
            )

            drawCircle(
                color = jointColor,
                radius = 3f * scale,
                center = point(head.startX, head.startY)
            )
        }
    }
}
