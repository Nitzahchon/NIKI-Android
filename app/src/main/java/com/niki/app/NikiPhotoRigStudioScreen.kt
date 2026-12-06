
package com.niki.app

import android.content.ContentValues
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.os.Build
import android.os.Environment
import android.os.SystemClock
import android.provider.MediaStore
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

@Composable
fun NikiPhotoRigStudioScreen(
    onSendToStudio: (NikiPhotoRigProject, Bitmap) -> Unit,
    onEditPhoto: (Bitmap) -> Unit = {},
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    var bitmap by remember { mutableStateOf<Bitmap?>(null) }
    var rig by remember { mutableStateOf<NikiPhotoRigProject?>(null) }
    var selectedPersonId by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }

    var status by remember {
        mutableStateOf("Choose a photo, then tap AUTO RIG.")
    }

    val selectedPerson = rig?.people?.firstOrNull {
        it.id == selectedPersonId
    } ?: rig?.people?.firstOrNull()

    val galleryPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.GetContent()
    ) { uri ->
        if (uri != null) {
            scope.launch {
                busy = true
                status = "Loading photo..."

                try {
                    val loaded = withContext(Dispatchers.IO) {
                        context.contentResolver
                            .openInputStream(uri)
                            ?.use { input ->
                                BitmapFactory.decodeStream(input)
                            }
                    }

                    if (loaded == null) {
                        status =
                            "NIKI could not open that photo. Choose another."
                    } else {
                        bitmap = loaded
                        rig = null
                        selectedPersonId = null
                        status = "Photo ready. Tap AUTO RIG."
                    }
                } catch (error: Exception) {
                    status = "Could not load photo: ${
                        error.localizedMessage ?: "unknown error"
                    }"
                } finally {
                    busy = false
                }
            }
        }
    }

    Column(
        modifier = modifier
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Text(
            text = "NIKI PHOTO RIG STUDIO",
            style = MaterialTheme.typography.headlineSmall,
            fontWeight = FontWeight.ExtraBold
        )

        Text(
            "Prepare a character photo for facial rigging and foreground separation."
        )

        OutlinedButton(
            onClick = {
                galleryPicker.launch("image/*")
            },
            enabled = !busy,
            modifier = Modifier.fillMaxWidth()
        ) {
            Text("CHOOSE PHOTO")
        }

        bitmap?.let { photo ->

            Card(
                shape = RoundedCornerShape(18.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .aspectRatio(
                            photo.width.toFloat() /
                                photo.height.toFloat()
                        )
                ) {
                    Image(
                        bitmap = photo.asImageBitmap(),
                        contentDescription = "Original selected photograph",
                        modifier = Modifier.fillMaxSize(),
                        contentScale = ContentScale.Fit
                    )

                    selectedPerson?.let { person ->
                        FacialRigOverlay(
                            landmarks = person.landmarks,
                            modifier = Modifier.fillMaxSize()
                        )
                    }
                }
            }

            Text(
                "ORIGINAL PHOTO — FACIAL LANDMARKS",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold
            )

            Text(
                "The coloured points show detected facial landmarks. " +
                    "The mouth outline shows the detected mouth position."
            )

            Button(
                onClick = {
                    scope.launch {
                        busy = true
                        status =
                            "NIKI is detecting faces and separating the foreground..."

                        try {
                            val result = withContext(Dispatchers.Default) {
                                NikiPhotoAutoRig.createRig(photo)
                            }

                            rig = result
                            selectedPersonId =
                                result.people.firstOrNull()?.id

                            status = buildString {
                                append(
                                    "Face detection complete: " +
                                        "${result.personCount} person(s). "
                                )

                                append(
                                    if (result.hasForegroundSegmentation) {
                                        "Foreground cutout created."
                                    } else {
                                        "Foreground separation failed or is unavailable."
                                    }
                                )
                            }
                        } catch (error: Exception) {
                            status = "Auto Rig failed: ${
                                error.localizedMessage
                                    ?: "Please try another photo."
                            }"
                        } finally {
                            busy = false
                        }
                    }
                },
                enabled = !busy,
                modifier = Modifier.fillMaxWidth()
            ) {
                Text("AUTO RIG — ONE TAP")
            }

            rig?.let { project ->

                // Motion controls use the same renderer interface
                // as the main NIKI photo-character preview.
                var selectedMotion by remember(project.projectId) {
                    mutableStateOf("idle")
                }

                var motionPlaying by remember(project.projectId) {
                    mutableStateOf(true)
                }

                var motionElapsedMs by remember(project.projectId) {
                    mutableLongStateOf(0L)
                }

                var motionSpeed by remember(project.projectId) {
                    mutableStateOf(1f)
                }

                var motionIntensity by remember(project.projectId) {
                    mutableStateOf(1f)
                }

                LaunchedEffect(
                    project.projectId,
                    selectedMotion
                ) {
                    motionElapsedMs = 0L
                    motionPlaying = true
                }

                LaunchedEffect(
                    project.projectId,
                    motionPlaying
                ) {
                    if (motionPlaying) {
                        val startedAt =
                            SystemClock.elapsedRealtime() -
                                motionElapsedMs

                        while (true) {
                            motionElapsedMs =
                                SystemClock.elapsedRealtime() -
                                    startedAt

                            delay(16L)
                        }
                    }
                }

                Card(
                    colors = CardDefaults.cardColors(
                        containerColor =
                            MaterialTheme.colorScheme.secondaryContainer
                    ),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Text(
                            "RIGGING RESULTS",
                            fontWeight = FontWeight.ExtraBold
                        )

                        Text("Detected people: ${project.personCount}")

                        Text(
                            "Facial rig: ${
                                if (project.hasFacialRig) {
                                    "Detected"
                                } else {
                                    "Landmarks only or unavailable"
                                }
                            }"
                        )

                        Text(
                            "Foreground segmentation: ${
                                if (project.hasForegroundSegmentation) {
                                    "Completed"
                                } else {
                                    project.segmentationStatus
                                }
                            }"
                        )

                        Text(
                            "Independent limb animation: ${
                                if (project.hasIndependentLimbLayers) {
                                    "Limb layers detected"
                                } else {
                                    "Not available"
                                }
                            }"
                        )

                        Text(
                            "Background reconstruction: ${
                                if (project.hasReconstructedBackground) {
                                    "Available"
                                } else {
                                    "Will be prepared by the renderer when possible"
                                }
                            }"
                        )
                    }
                }

                if (project.hasForegroundSegmentation) {
                    Text(
                        "SEGMENTED CHARACTER PREVIEW",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold
                    )

                    NikiPhotoCharacterRenderer(
                        project = project,
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 220.dp, max = 420.dp),
                        selectedMotion = selectedMotion,
                        elapsedMs = motionElapsedMs,
                        speed = motionSpeed,
                        intensity = motionIntensity,
                        showControls = true,
                        isPlaying = motionPlaying,
                        onMotionChange = {
                            selectedMotion = it
                        },
                        onPlayingChange = {
                            motionPlaying = it
                        },
                        onReset = {
                            motionElapsedMs = 0L
                            motionPlaying = false
                        },
                        onSpeedChange = {
                            motionSpeed = it
                        },
                        onIntensityChange = {
                            motionIntensity = it
                        }
                    )

                    Text(
                        "The original photograph remains stationary. " +
                            "Only detected independent body-part layers " +
                            "are animated. If the required layers are " +
                            "unavailable, the preview stays on the original photo."
                    )
                }

                if (project.people.isEmpty()) {
                    Text(
                        "No clear faces were detected. The foreground " +
                            "segmentation result may still be available, " +
                            "but facial rigging needs a clearer photo."
                    )
                }

                if (project.people.size > 1) {
                    Text(
                        "SELECT CHARACTER",
                        fontWeight = FontWeight.Bold
                    )

                    project.people.forEach { person ->
                        OutlinedButton(
                            onClick = {
                                selectedPersonId = person.id
                            },
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text(
                                if (selectedPerson?.id == person.id) {
                                    "✓ ${person.displayName} — Selected"
                                } else {
                                    person.displayName
                                }
                            )
                        }
                    }
                }

                selectedPerson?.let { person ->
                    Card(
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier.padding(14.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Text(
                                person.displayName,
                                fontWeight = FontWeight.Bold
                            )

                            Text(
                                "Facial landmarks: ${person.landmarks.size}"
                            )

                            Text(
                                "Head rotation — " +
                                    "Yaw: ${person.headYaw.toInt()}°, " +
                                    "Pitch: ${person.headPitch.toInt()}°, " +
                                    "Roll: ${person.headRoll.toInt()}°"
                            )

                            Text(
                                if (
                                    person.landmarks.containsKey("mouth_left") &&
                                    person.landmarks.containsKey("mouth_right")
                                ) {
                                    "Mouth position detected."
                                } else {
                                    "Mouth landmarks were not fully detected."
                                }
                            )
                        }
                    }
                }

                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    OutlinedButton(
                        onClick = {
                            onEditPhoto(photo)
                        },
                        modifier = Modifier.weight(1f)
                    ) {
                        Text("EDIT PHOTO")
                    }

                    Button(
                        onClick = {
                            onSendToStudio(project, photo)
                        },
                        modifier = Modifier.weight(1f),
                        enabled = project.personCount > 0
                    ) {
                        Text("SEND TO STUDIO")
                    }
                }

                OutlinedButton(
                    onClick = {
                        scope.launch {
                            busy = true
                            status = "Saving photo, cutout and rig data..."

                            try {
                                withContext(Dispatchers.IO) {
                                    savePhotoAndRig(
                                        context = context,
                                        bitmap = photo,
                                        project = project
                                    )
                                }

                                status =
                                    "Photo, available cutout and rig data saved."
                            } catch (error: Exception) {
                                status = "Save failed: ${
                                    error.localizedMessage ?: "unknown error"
                                }"
                            } finally {
                                busy = false
                            }
                        }
                    },
                    enabled = !busy,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text("SAVE PHOTO + RIG DATA")
                }
            }
        }

        if (busy) {
            CircularProgressIndicator()
        }

        Card(
            modifier = Modifier.fillMaxWidth()
        ) {
            Text(
                text = status,
                modifier = Modifier.padding(14.dp),
                style = MaterialTheme.typography.bodyMedium
            )
        }

        Text(
            "Current PhotoRig stage: face detection, facial landmark " +
                "positioning and foreground separation. Independent " +
                "body-part movement, background reconstruction, mouth " +
                "deformation and final lip-sync rendering are later stages.",
            style = MaterialTheme.typography.bodySmall
        )

        Spacer(Modifier.heightIn(min = 8.dp))
    }
}

@Composable
private fun FacialRigOverlay(
    landmarks: Map<String, NikiRigPoint>,
    modifier: Modifier = Modifier
) {
    Canvas(modifier = modifier) {
        val canvasWidth = size.width
        val canvasHeight = size.height

        fun point(name: String): Offset? {
            val value = landmarks[name] ?: return null

            return Offset(
                x = value.x.coerceIn(0f, 1f) * canvasWidth,
                y = value.y.coerceIn(0f, 1f) * canvasHeight
            )
        }

        val mouthLeft = point("mouth_left")
        val mouthRight = point("mouth_right")
        val mouthBottom = point("mouth_bottom")

        if (mouthLeft != null && mouthRight != null) {
            val left = minOf(mouthLeft.x, mouthRight.x)
            val right = maxOf(mouthLeft.x, mouthRight.x)
            val centerY = (mouthLeft.y + mouthRight.y) / 2f
            val mouthWidth = (right - left).coerceAtLeast(2f)

            val topY = centerY - mouthWidth * 0.16f
            val bottomY = mouthBottom?.y
                ?.coerceAtLeast(centerY + mouthWidth * 0.08f)
                ?: (centerY + mouthWidth * 0.16f)

            drawOval(
                color = Color.Red,
                topLeft = Offset(left, topY),
                size = Size(
                    width = mouthWidth,
                    height = (bottomY - topY).coerceAtLeast(2f)
                ),
                style = Stroke(width = 3.dp.toPx())
            )
        }

        landmarks.forEach { (name, rigPoint) ->
            if (
                name != "mouth_left" &&
                name != "mouth_right" &&
                name != "mouth_bottom"
            ) {
                val position = Offset(
                    x = rigPoint.x.coerceIn(0f, 1f) * canvasWidth,
                    y = rigPoint.y.coerceIn(0f, 1f) * canvasHeight
                )

                drawCircle(
                    color = Color.Cyan,
                    radius = 4.dp.toPx(),
                    center = position
                )
            }
        }

        listOfNotNull(
            mouthLeft,
            mouthRight,
            mouthBottom
        ).forEach {
            drawCircle(
                color = Color.Red,
                radius = 4.dp.toPx(),
                center = Offset(
                    it.x.coerceIn(0f, canvasWidth),
                    it.y.coerceIn(0f, canvasHeight)
                )
            )
        }
    }
}

private fun savePhotoAndRig(
    context: Context,
    bitmap: Bitmap,
    project: NikiPhotoRigProject
) {
    val resolver = context.contentResolver
    val imageFolder = Environment.DIRECTORY_PICTURES + "/NIKI"

    fun saveImage(
        image: Bitmap,
        displayName: String,
        mimeType: String
    ) {
        val values = ContentValues().apply {
            put(MediaStore.Images.Media.DISPLAY_NAME, displayName)
            put(MediaStore.Images.Media.MIME_TYPE, mimeType)

            if (Build.VERSION.SDK_INT >= 29) {
                put(
                    MediaStore.Images.Media.RELATIVE_PATH,
                    imageFolder
                )
                put(MediaStore.Images.Media.IS_PENDING, 1)
            }
        }

        val uri = resolver.insert(
            MediaStore.Images.Media.EXTERNAL_CONTENT_URI,
            values
        ) ?: error("Could not create image file: $displayName")

        resolver.openOutputStream(uri)?.use { output ->
            val format = if (mimeType == "image/png") {
                Bitmap.CompressFormat.PNG
            } else {
                Bitmap.CompressFormat.JPEG
            }

            val quality = if (format == Bitmap.CompressFormat.PNG) {
                100
            } else {
                95
            }

            if (!image.compress(format, quality, output)) {
                error("Could not write image: $displayName")
            }
        } ?: error("Could not open image output: $displayName")

        if (Build.VERSION.SDK_INT >= 29) {
            val completed = ContentValues().apply {
                put(MediaStore.Images.Media.IS_PENDING, 0)
            }
            resolver.update(uri, completed, null, null)
        }
    }

    saveImage(
        image = bitmap,
        displayName = "${project.projectId}_original.jpg",
        mimeType = "image/jpeg"
    )

    project.foregroundCutout?.let { cutout ->
        if (!cutout.isRecycled) {
            saveImage(
                image = cutout,
                displayName = "${project.projectId}_cutout.png",
                mimeType = "image/png"
            )
        }
    }

    val rigJson = project.toJson().toString(2)

    if (Build.VERSION.SDK_INT >= 29) {
        val jsonValues = ContentValues().apply {
            put(
                MediaStore.MediaColumns.DISPLAY_NAME,
                "${project.projectId}.json"
            )
            put(
                MediaStore.MediaColumns.MIME_TYPE,
                "application/json"
            )
            put(
                MediaStore.MediaColumns.RELATIVE_PATH,
                Environment.DIRECTORY_DOWNLOADS + "/NIKI"
            )
            put(MediaStore.MediaColumns.IS_PENDING, 1)
        }

        val jsonUri = resolver.insert(
            MediaStore.Downloads.EXTERNAL_CONTENT_URI,
            jsonValues
        ) ?: error("Photo saved, but rig-data file could not be created.")

        resolver.openOutputStream(jsonUri)?.bufferedWriter()?.use {
            it.write(rigJson)
        } ?: error("Photo saved, but rig-data file could not be written.")

        val completed = ContentValues().apply {
            put(MediaStore.MediaColumns.IS_PENDING, 0)
        }
        resolver.update(jsonUri, completed, null, null)
    } else {
        val directory = File(
            context.getExternalFilesDir(Environment.DIRECTORY_DOCUMENTS),
            "NIKI"
        ).apply {
            mkdirs()
        }

        File(
            directory,
            "${project.projectId}.json"
        ).writeText(rigJson)
    }
}

private fun NikiPhotoRigProject.toJson(): JSONObject {
    val peopleArray = JSONArray()

    people.forEach { person ->
        val landmarksJson = JSONObject()

        person.landmarks.forEach { (name, point) ->
            landmarksJson.put(
                name,
                JSONObject()
                    .put("x", point.x)
                    .put("y", point.y)
            )
        }

        val personJson = JSONObject()
            .put("id", person.id)
            .put("displayName", person.displayName)
            .put(
                "faceBoundsNormalized",
                JSONArray(person.normalizedFaceBounds)
            )
            .put("landmarks", landmarksJson)
            .put("headYaw", person.headYaw)
            .put("headPitch", person.headPitch)
            .put("headRoll", person.headRoll)
            .put(
                "smilingProbability",
                person.smilingProbability ?: JSONObject.NULL
            )
            .put(
                "leftEyeOpenProbability",
                person.leftEyeOpenProbability ?: JSONObject.NULL
            )
            .put(
                "rightEyeOpenProbability",
                person.rightEyeOpenProbability ?: JSONObject.NULL
            )
            .put("characterType", person.characterType)
            .put("detectionConfidence", person.detectionConfidence)

        peopleArray.put(personJson)
    }

    return JSONObject()
        .put("projectId", projectId)
        .put("rigVersion", rigVersion)
        .put("rigType", rigType)
        .put("sourceWidth", sourceWidth)
        .put("sourceHeight", sourceHeight)
        .put("createdAtMillis", createdAtMillis)
        .put("selectedCharacterId", selectedCharacterId)
        .put("animationReady", animationReady)
        .put("backgroundPreserved", backgroundPreserved)
        .put("segmentationStatus", segmentationStatus)
        .put("hasForegroundSegmentation", hasForegroundSegmentation)
        .put("people", peopleArray)
}
