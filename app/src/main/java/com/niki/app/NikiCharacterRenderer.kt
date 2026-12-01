@Composable
fun NikiPhotoCharacterRenderer(
    project: NikiPhotoRigProject,
    modifier: Modifier = Modifier
) {
    var selectedMotion by remember(project.projectId) {
        mutableStateOf("idle")
    }
    var isPlaying by remember(project.projectId) {
        mutableStateOf(false)
    }
    var elapsedMs by remember(project.projectId) {
        mutableLongStateOf(0L)
    }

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

        if (backgroundBitmap == null &&
            project.sourceImage != null &&
            bodyLayers.isNotEmpty()
        ) {
            backgroundBitmap = withContext(Dispatchers.Default) {
                try {
                    NikiBackgroundReconstructor.reconstruct(
                        source = project.sourceImage!!,
                        layers = NikiBodyRigLayers(
                            leftUpperArm = bodyLayers.find { it.partId == "left_upper_arm" },
                            leftLowerArm = bodyLayers.find { it.partId == "left_lower_arm" },
                            rightUpperArm = bodyLayers.find { it.partId == "right_upper_arm" },
                            rightLowerArm = bodyLayers.find { it.partId == "right_lower_arm" },
                            leftUpperLeg = bodyLayers.find { it.partId == "left_upper_leg" },
                            leftLowerLeg = bodyLayers.find { it.partId == "left_lower_leg" },
                            rightUpperLeg = bodyLayers.find { it.partId == "right_upper_leg" },
                            rightLowerLeg = bodyLayers.find { it.partId == "right_lower_leg" },
                            head = bodyLayers.find { it.partId == "head" },
                            torso = bodyLayers.find { it.partId == "torso" }
                        )
                    )
                } catch (_: Exception) {
                    null
                }
            }
        }
    }

    LaunchedEffect(isPlaying) {
        if (isPlaying) {
            val start = SystemClock.elapsedRealtime() - elapsedMs
            while (true) {
                elapsedMs = SystemClock.elapsedRealtime() - start
                delay(16L)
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
            if (layer.bitmap.isRecycled) null
            else layer to layer.bitmap.asImageBitmap()
        }
    }

    Column(
        modifier = modifier,
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Canvas(
            modifier = Modifier
                .fillMaxWidth()
                .height(330.dp)
                .background(Color(0xFF171717), RoundedCornerShape(12.dp))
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

            // Background remains stationary.
            if (backgroundImage != null) {
                drawImage(
                    backgroundImage,
                    dstOffset = destinationOffset,
                    dstSize = destinationSize
                )
            }

            val person = project.people.firstOrNull {
                it.characterRig?.limbLayers?.allLayers?.isNotEmpty() == true
            }

            if (layerImages.isNotEmpty() && cutoutImage != null) {
                val corePath = Path()

                person?.normalizedFaceBounds?.takeIf { it.size >= 4 }?.let {
                    val left = offsetX + it[0] * sourceWidth * scale
                    val top = offsetY + it[1] * sourceHeight * scale
                    val right = offsetX + it[2] * sourceWidth * scale
                    val bottom = offsetY + it[3] * sourceHeight * scale

                    corePath.addRect(
                        Rect(
                            left - (right - left) * 0.12f,
                            top - (bottom - top) * 0.12f,
                            right + (right - left) * 0.12f,
                            bottom + (bottom - top) * 0.12f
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

                if (ls != null && rs != null && lh != null && rh != null) {
                    fun point(p: NikiRigPoint) = Offset(
                        offsetX + p.x * sourceWidth * scale,
                        offsetY + p.y * sourceHeight * scale
                    )

                    val a = point(ls)
                    val b = point(rs)
                    val c = point(rh)
                    val d = point(lh)

                    val shoulderCenter = (a.x + b.x) / 2f
                    val hipCenter = (c.x + d.x) / 2f
                    val shoulderHalf = kotlin.math.abs(b.x - a.x) * 0.62f
                    val hipHalf = kotlin.math.abs(c.x - d.x) * 0.62f

                    corePath.moveTo(shoulderCenter - shoulderHalf, a.y)
                    corePath.lineTo(shoulderCenter + shoulderHalf, b.y)
                    corePath.lineTo(hipCenter + hipHalf, c.y)
                    corePath.lineTo(hipCenter - hipHalf, d.y)
                    corePath.close()
                }

                if (!corePath.isEmpty) {
                    clipPath(corePath) {
                        drawImage(
                            cutoutImage,
                            dstOffset = destinationOffset,
                            dstSize = destinationSize
                        )
                    }
                }
            } else if (cutoutImage != null) {
                drawImage(
                    cutoutImage,
                    dstOffset = destinationOffset,
                    dstSize = destinationSize
                )
            }

            val phase = (elapsedMs % 4000L).toFloat() / 4000f

            layerImages.forEach { (layer, image) ->
                val angle = if (isPlaying) {
                    photoMotionAngle(
                        partId = layer.partId,
                        phase = phase,
                        preset = selectedMotion
                    )
                } else {
                    0f
                }

                val pivot = Offset(
                    offsetX + layer.pivot.x.coerceIn(0f, 1f) *
                        sourceWidth * scale,
                    offsetY + layer.pivot.y.coerceIn(0f, 1f) *
                        sourceHeight * scale
                )

                val layerOffset = IntOffset(
                    (offsetX + layer.imageLeft * scale).roundToInt(),
                    (offsetY + layer.imageTop * scale).roundToInt()
                )

                val layerSize = IntSize(
                    (layer.bitmap.width * scale).roundToInt().coerceAtLeast(1),
                    (layer.bitmap.height * scale).roundToInt().coerceAtLeast(1)
                )

                rotate(
                    degrees = layer.rotationDegrees + angle,
                    pivot = pivot
                ) {
                    drawImage(
                        image,
                        dstOffset = layerOffset,
                        dstSize = layerSize
                    )
                }
            }
        }

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            listOf("idle", "wave", "walk").forEach { motion ->
                FilterChip(
                    selected = selectedMotion == motion,
                    onClick = {
                        selectedMotion = motion
                        elapsedMs = 0L
                        isPlaying = motion != "idle"
                    },
                    label = {
                        Text(motion.replaceFirstChar { it.uppercase() })
                    }
                )
            }
        }

        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(
                onClick = { isPlaying = !isPlaying },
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
                    selectedMotion = "idle"
                }
            ) {
                Text("Reset")
            }
        }

        Text(
            text = when {
                layerImages.isEmpty() ->
                    "No separate body parts were extracted. Character remains still."
                backgroundImage == null ->
                    "Background reconstruction unavailable."
                else ->
                    "${layerImages.size} independent body parts detected."
            },
            color = Color.LightGray,
            fontSize = 10.sp
        )
    }
}
