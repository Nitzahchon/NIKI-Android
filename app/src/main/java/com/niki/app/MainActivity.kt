package com.niki.app

import android.Manifest
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.media.MediaPlayer
import android.media.MediaRecorder
import android.media.audiofx.Visualizer
import android.net.Uri
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.widget.VideoView
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.media3.common.util.UnstableApi
import kotlinx.coroutines.withContext
import kotlinx.coroutines.Dispatchers
import java.io.File
import kotlin.math.abs
import kotlin.math.sqrt

private val NikiBlack = Color(0xFF090909)
private val NikiPanel = Color(0xFF191919)
private val NikiYellow = Color(0xFFFFD54F)
private val NikiPink = Color(0xFFE91E8C)
private val NikiWhite = Color(0xFFFFFFFF)

data class EditorMedia(
    val uri: Uri,
    val name: String,
    val type: String
)

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        setContent {
            MaterialTheme {
                NikiApp()
            }
        }
    }
}

@Composable
fun NikiApp() {
    EditorScreen()
}

@OptIn(UnstableApi::class)
@Composable
fun EditorScreen() {
    val context = LocalContext.current
    val mainHandler = remember { Handler(Looper.getMainLooper()) }

    val videoExporter = remember(context) {
        NikiVideoExporter(context)
    }

    var mediaList by remember {
        mutableStateOf(emptyList<EditorMedia>())
    }

    var selectedMedia by remember {
        mutableStateOf<EditorMedia?>(null)
    }

    var audioUri by remember {
        mutableStateOf<Uri?>(null)
    }

    var imageBitmap by remember {
        mutableStateOf<Bitmap?>(null)
    }

    var photoRig by remember {
        mutableStateOf<NikiPhotoRigProject?>(null)
    }

    var detectedPeopleCount by remember {
        mutableIntStateOf(0)
    }

    var selectedPersonIndex by remember {
        mutableIntStateOf(0)
    }

    var mouthPosition by remember {
        mutableStateOf(NikiMouthPosition())
    }

    var mouthOpenness by remember {
        mutableFloatStateOf(0f)
    }

    var audioPlayer by remember {
        mutableStateOf<MediaPlayer?>(null)
    }

    var videoView by remember {
        mutableStateOf<VideoView?>(null)
    }

    var visualizer by remember {
        mutableStateOf<Visualizer?>(null)
    }

    var isPlaying by remember {
        mutableStateOf(false)
    }

    var recorder by remember {
        mutableStateOf<MediaRecorder?>(null)
    }

    var isRecording by remember {
        mutableStateOf(false)
    }

    var recordingMessage by remember {
        mutableStateOf("Import audio or record a voice-over.")
    }

    var isExporting by remember {
        mutableStateOf(false)
    }

    var selectedTool by remember {
        mutableStateOf("Media")
    }

    // Shared photographic body-motion state.
    var selectedPhotoMotion by remember {
        mutableStateOf("idle")
    }

    var photoMotionPlaying by remember {
        mutableStateOf(false)
    }

    var photoMotionElapsedMs by remember {
        mutableLongStateOf(0L)
    }

    var photoMotionSpeed by remember {
        mutableFloatStateOf(1f)
    }

    var photoMotionIntensity by remember {
        mutableFloatStateOf(1f)
    }

    LaunchedEffect(photoMotionPlaying, selectedPhotoMotion) {
        if (photoMotionPlaying) {
            val startedAt =
                android.os.SystemClock.elapsedRealtime() -
                    photoMotionElapsedMs

            while (true) {
                photoMotionElapsedMs =
                    android.os.SystemClock.elapsedRealtime() -
                        startedAt

                kotlinx.coroutines.delay(16L)
            }
        }
    }

    var effectStrength by remember {
        mutableFloatStateOf(0.5f)
    }

    /*
     * IMPORT MULTIPLE MEDIA FILES.
     */
    val mediaPicker = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenMultipleDocuments()
    ) { uris ->
        val imported = uris.mapIndexed { index, uri ->
            try {
                context.contentResolver.takePersistableUriPermission(
                    uri,
                    android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION
                )
            } catch (_: Exception) {
            }

            val mime = context.contentResolver.getType(uri) ?: ""

            val type = when {
                mime.startsWith("image/") -> "Image"
                mime.startsWith("video/") -> "Video"
                mime.startsWith("audio/") -> "Audio"
                else -> "Media"
            }

            EditorMedia(
                uri = uri,
                name = "Media ${mediaList.size + index + 1}",
                type = type
            )
        }

        mediaList = mediaList + imported

        imported.firstOrNull { it.type == "Audio" }?.let {
            audioUri = it.uri
            recordingMessage = "Audio imported."
        }

        imported.firstOrNull {
            it.type == "Image" || it.type == "Video"
        }?.let {
            selectedMedia = it
        }

        if (imported.isNotEmpty()) {
            recordingMessage =
                "${imported.size} media item(s) imported."
        }
    }

    /*
     * IMPORT AUDIO SEPARATELY.
     */
    val audioPicker = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            try {
                context.contentResolver.takePersistableUriPermission(
                    uri,
                    android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION
                )
            } catch (_: Exception) {
            }

            audioUri = uri
            recordingMessage = "Audio imported successfully."
        }
    }

    /*
     * MICROPHONE PERMISSION.
     */
    val microphonePermission = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        recordingMessage = if (granted) {
            "Microphone permission granted. Tap Record again."
        } else {
            "Microphone permission denied."
        }
    }

    /*
     * PAUSE PLAYBACK.
     */
    fun pausePlayback() {
        isPlaying = false
        mouthOpenness = 0f

        try {
            audioPlayer?.pause()
        } catch (_: Exception) {
        }

        try {
            videoView?.pause()
        } catch (_: Exception) {
        }

        try {
            visualizer?.enabled = false
        } catch (_: Exception) {
        }
    }

    /*
     * EXPORT ALL IMPORTED PICTURES WITH SELECTED AUDIO.
     */
    fun exportVideo() {
        val pictures = mediaList
            .filter { it.type == "Image" }
            .map { it.uri }

        if (pictures.isEmpty()) {
            recordingMessage =
                "Import at least one picture before exporting."
            return
        }

        if (isExporting) return

        pausePlayback()

        isExporting = true
        recordingMessage =
            "Exporting ${pictures.size} picture(s) into an MP4 video..."

        videoExporter.export(
            imageUris = pictures,
            audioUri = audioUri,
            onComplete = { savedUri ->
                isExporting = false
                recordingMessage =
                    "Video exported successfully. Saved in Movies/NIKI."
            },
            onError = { error ->
                isExporting = false
                recordingMessage = "Export failed: $error"
            }
        )
    }

    /*
     * RESET AUDIO RESOURCES WHEN SELECTED AUDIO CHANGES.
     */
    LaunchedEffect(audioUri) {
        try {
            visualizer?.enabled = false
            visualizer?.release()
        } catch (_: Exception) {
        }

        visualizer = null

        try {
            audioPlayer?.release()
        } catch (_: Exception) {
        }

        audioPlayer = null
        mouthOpenness = 0f
    }

    /*
     * LOAD SELECTED PHOTOGRAPH AND DETECT FACES.
     */
    LaunchedEffect(selectedMedia?.uri) {
        val media = selectedMedia

        imageBitmap = null
        photoRig = null
        selectedPhotoMotion = "idle"
        photoMotionElapsedMs = 0L
        photoMotionPlaying = false
        detectedPeopleCount = 0
        selectedPersonIndex = 0
        mouthPosition = NikiMouthPosition()
        mouthOpenness = 0f

        if (media?.type == "Image") {
            val bitmap = withContext(Dispatchers.IO) {
                try {
                    context.contentResolver
                        .openInputStream(media.uri)
                        ?.use { BitmapFactory.decodeStream(it) }
                } catch (_: Exception) {
                    null
                }
            }

            imageBitmap = bitmap

            if (bitmap != null) {
                try {
                    val rig = withContext(Dispatchers.Default) {
                        NikiPhotoAutoRig.createRig(bitmap)
                    }

                    photoRig = rig
                    photoMotionPlaying = true
                    detectedPeopleCount = rig.people.size

                    val person = rig.people.firstOrNull()
                    val left = person?.landmarks?.get("mouth_left")
                    val right = person?.landmarks?.get("mouth_right")
                    val bottom = person?.landmarks?.get("mouth_bottom")

                    if (left != null && right != null) {
                        mouthPosition = NikiMouthPosition(
                            x = (left.x + right.x) / 2f,
                            y = if (bottom != null) {
                                (left.y + right.y + bottom.y) / 3f
                            } else {
                                (left.y + right.y) / 2f
                            },
                            width = abs(right.x - left.x)
                                .coerceIn(0.008f, 0.12f)
                        )
                    }

                    recordingMessage =
                        if (rig.personCount > 0) {
                            "${rig.personCount} face(s) detected."
                        } else {
                            "No clear face detected. Try a front-facing photo."
                        }
                } catch (error: Exception) {
                    recordingMessage =
                        "Face detection failed: ${error.localizedMessage}"
                }
            } else {
                recordingMessage =
                    "NIKI could not load that photograph."
            }
        }
    }

    /*
     * UPDATE MOUTH POSITION WHEN ANOTHER PERSON IS SELECTED.
     */
    LaunchedEffect(selectedPersonIndex, photoRig) {
        val person = photoRig
            ?.people
            ?.getOrNull(selectedPersonIndex)

        val left = person?.landmarks?.get("mouth_left")
        val right = person?.landmarks?.get("mouth_right")
        val bottom = person?.landmarks?.get("mouth_bottom")

        if (left != null && right != null) {
            mouthPosition = NikiMouthPosition(
                x = (left.x + right.x) / 2f,
                y = if (bottom != null) {
                    (left.y + right.y + bottom.y) / 3f
                } else {
                    (left.y + right.y) / 2f
                },
                width = abs(right.x - left.x)
                    .coerceIn(0.008f, 0.12f)
            )
        }

        mouthOpenness = 0f
    }

    /*
     * AUDIO VISUALIZER.
     */
    fun attachAudioVisualizer(player: MediaPlayer) {
        try {
            visualizer?.enabled = false
            visualizer?.release()
            visualizer = null

            val newVisualizer = Visualizer(player.audioSessionId)
            val captureSize = Visualizer.getCaptureSizeRange()[1]

            newVisualizer.captureSize = captureSize

            newVisualizer.setDataCaptureListener(
                object : Visualizer.OnDataCaptureListener {
                    override fun onWaveFormDataCapture(
                        visualizer: Visualizer?,
                        waveform: ByteArray?,
                        samplingRate: Int
                    ) {
                        if (waveform == null || waveform.isEmpty()) return

                        var total = 0.0

                        for (sample in waveform) {
                            val value = (sample.toInt() and 0xFF) - 128
                            total += value.toDouble() * value.toDouble()
                        }

                        val rms = sqrt(total / waveform.size)
                        val openness = (rms / 48.0)
                            .toFloat()
                            .coerceIn(0f, 1f)

                        mainHandler.post {
                            mouthOpenness = openness
                        }
                    }

                    override fun onFftDataCapture(
                        visualizer: Visualizer?,
                        fft: ByteArray?,
                        samplingRate: Int
                    ) {
                    }
                },
                Visualizer.getMaxCaptureRate(),
                true,
                false
            )

            newVisualizer.enabled = true
            visualizer = newVisualizer
        } catch (_: Exception) {
            recordingMessage =
                "Audio is playing, but waveform analysis is unavailable."
            mouthOpenness = 0f
        }
    }

    /*
     * STOP PLAYBACK.
     */
    fun stopPlayback() {
        isPlaying = false
        mouthOpenness = 0f

        try {
            audioPlayer?.pause()
            audioPlayer?.seekTo(0)
        } catch (_: Exception) {
        }

        try {
            videoView?.pause()
            videoView?.seekTo(0)
        } catch (_: Exception) {
        }

        try {
            visualizer?.enabled = false
        } catch (_: Exception) {
        }
    }

    /*
     * PLAY SELECTED VIDEO AND/OR AUDIO.
     */
    fun playPlayback() {
        if (selectedMedia == null && audioUri == null) {
            recordingMessage =
                "Import a photo, video or audio first."
            return
        }

        try {
            if (selectedMedia?.type == "Video") {
                videoView?.start()
            }

            val selectedAudio = audioUri

            if (selectedAudio != null) {
                var player = audioPlayer

                if (player == null) {
                    player = MediaPlayer.create(context, selectedAudio)
                    audioPlayer = player
                }

                if (player == null) {
                    recordingMessage =
                        "NIKI could not open the audio file."
                    return
                }

                player.setOnCompletionListener {
                    isPlaying = false
                    mouthOpenness = 0f

                    try {
                        visualizer?.enabled = false
                        player.seekTo(0)
                    } catch (_: Exception) {
                    }
                }

                if (
                    ContextCompat.checkSelfPermission(
                        context,
                        Manifest.permission.RECORD_AUDIO
                    ) == PackageManager.PERMISSION_GRANTED
                ) {
                    attachAudioVisualizer(player)
                } else {
                    recordingMessage =
                        "Audio will play. Grant microphone permission for live mouth analysis."
                }

                player.start()
            }

            isPlaying = true
        } catch (error: Exception) {
            recordingMessage =
                "Unable to start preview: ${error.localizedMessage}"
        }
    }

    /*
     * REMOVE SELECTED PICTURE OR VIDEO FROM THE PROJECT.
     */
    fun removePicture() {
        pausePlayback()

        val removed = selectedMedia

        try {
            videoView?.stopPlayback()
        } catch (_: Exception) {
        }

        videoView = null

        if (removed != null) {
            mediaList = mediaList.filterNot {
                it.uri == removed.uri
            }
        }

        selectedMedia = mediaList.firstOrNull {
            it.type == "Image" || it.type == "Video"
        }

        imageBitmap = null
        photoRig = null
        detectedPeopleCount = 0
        selectedPersonIndex = 0
        mouthPosition = NikiMouthPosition()
        mouthOpenness = 0f

        recordingMessage =
            "Selected picture removed. Other pictures and audio have been kept."
    }

    /*
     * REMOVE AUDIO WITHOUT REMOVING PICTURES.
     */
    fun removeAudio() {
        pausePlayback()

        try {
            visualizer?.enabled = false
            visualizer?.release()
        } catch (_: Exception) {
        }

        visualizer = null

        try {
            audioPlayer?.release()
        } catch (_: Exception) {
        }

        audioPlayer = null
        audioUri = null
        mouthOpenness = 0f

        recordingMessage = "Audio removed."
    }

    /*
     * START MICROPHONE RECORDING.
     */
    fun beginRecording() {
        val granted = ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.RECORD_AUDIO
        ) == PackageManager.PERMISSION_GRANTED

        if (!granted) {
            microphonePermission.launch(
                Manifest.permission.RECORD_AUDIO
            )
            return
        }

        try {
            val folder = context.getExternalFilesDir(
                android.os.Environment.DIRECTORY_MUSIC
            ) ?: context.filesDir

            val file = File(
                folder,
                "NIKI_${System.currentTimeMillis()}.m4a"
            )

            val newRecorder = MediaRecorder()

            newRecorder.setAudioSource(MediaRecorder.AudioSource.MIC)
            newRecorder.setOutputFormat(MediaRecorder.OutputFormat.MPEG_4)
            newRecorder.setAudioEncoder(MediaRecorder.AudioEncoder.AAC)
            newRecorder.setOutputFile(file.absolutePath)
            newRecorder.prepare()
            newRecorder.start()

            lastNikiRecordingFile = file
            recorder = newRecorder
            isRecording = true
            recordingMessage = "Recording in progress..."
        } catch (error: Exception) {
            recordingMessage =
                "Could not start recording: ${error.localizedMessage}"
        }
    }

    /*
     * FINISH RECORDING.
     */
    fun finishRecording() {
        try {
            recorder?.stop()
            recorder?.release()
            recorder = null
            isRecording = false

            val file = lastNikiRecordingFile

            if (file != null && file.exists() && file.length() > 0L) {
                audioUri = Uri.fromFile(file)
                recordingMessage =
                    "Voice recording saved and ready."
            } else {
                recordingMessage = "The recording file is empty."
            }
        } catch (error: Exception) {
            recordingMessage =
                "Recording could not be saved: ${error.localizedMessage}"

            try {
                recorder?.release()
            } catch (_: Exception) {
            }

            recorder = null
            isRecording = false
        }
    }

    /*
     * RELEASE RESOURCES.
     */
    DisposableEffect(Unit) {
        onDispose {
            try {
                visualizer?.enabled = false
                visualizer?.release()
            } catch (_: Exception) {
            }

            try {
                audioPlayer?.release()
            } catch (_: Exception) {
            }

            try {
                videoView?.stopPlayback()
            } catch (_: Exception) {
            }

            try {
                recorder?.release()
            } catch (_: Exception) {
            }
        }
    }

    /*
     * MAIN EDITOR INTERFACE.
     */
    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(NikiBlack)
            .padding(12.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column {
                Text(
                    "NIKI",
                    color = NikiYellow,
                    fontSize = 27.sp,
                    fontWeight = FontWeight.ExtraBold
                )

                Text(
                    "Your Voice. Your Story. Your Victory.",
                    color = NikiPink,
                    fontSize = 10.sp
                )
            }

            Text(
                "VIDEO EDITOR",
                color = NikiWhite,
                fontWeight = FontWeight.Bold,
                fontSize = 12.sp
            )
        }

        Spacer(Modifier.height(10.dp))

        /*
         * PREVIEW WINDOW.
         */
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f)
                .clip(RoundedCornerShape(16.dp))
                .background(Color.Black),
            contentAlignment = Alignment.Center
        ) {
            when (selectedMedia?.type) {
                "Image" -> {
                    val bitmap = imageBitmap

                    if (bitmap != null) {
                        Box(
                            modifier = Modifier.fillMaxSize()
                        ) {
                            val activeRig = photoRig

                            if (activeRig != null) {
                                NikiPhotoCharacterRenderer(
                                    project = activeRig,
                                    modifier = Modifier.fillMaxSize(),
                                    selectedMotion = selectedPhotoMotion,
                                    elapsedMs = photoMotionElapsedMs,
                                    speed = photoMotionSpeed,
                                    intensity = photoMotionIntensity,
                                    isPlaying = photoMotionPlaying,
                                    showControls = false
                                )
                            } else {
                                Image(
                                    bitmap = bitmap.asImageBitmap(),
                                    contentDescription = "NIKI photo preview",
                                    modifier = Modifier.fillMaxSize(),
                                    contentScale = ContentScale.Fit
                                )
                            }

                            Canvas(
                                modifier = Modifier.fillMaxSize()
                            ) {
                                val imageAspect =
                                    bitmap.width.toFloat() / bitmap.height.toFloat()

                                val canvasAspect =
                                    size.width / size.height

                                val imageWidth: Float
                                val imageHeight: Float
                                val imageLeft: Float
                                val imageTop: Float

                                if (canvasAspect > imageAspect) {
                                    imageHeight = size.height
                                    imageWidth = imageHeight * imageAspect
                                    imageLeft =
                                        (size.width - imageWidth) / 2f
                                    imageTop = 0f
                                } else {
                                    imageWidth = size.width
                                    imageHeight = imageWidth / imageAspect
                                    imageLeft = 0f
                                    imageTop =
                                        (size.height - imageHeight) / 2f
                                }

                                val position = mouthPosition

                                val centerX =
                                    imageLeft + imageWidth * position.x

                                val centerY =
                                    imageTop + imageHeight * position.y

                                val halfWidth =
                                    imageWidth *
                                        position.width.coerceIn(0.008f, 0.12f) / 2f

                                val openness =
                                    mouthOpenness.coerceIn(0f, 1f)

                                val mouthHeight =
                                    maxOf(
                                        1.5f,
                                        halfWidth * (0.06f + openness * 0.48f)
                                    )

                                val mouthPath = Path().apply {
                                    moveTo(
                                        centerX - halfWidth,
                                        centerY
                                    )

                                    cubicTo(
                                        centerX - halfWidth * 0.60f,
                                        centerY - mouthHeight * 0.85f,
                                        centerX - halfWidth * 0.20f,
                                        centerY - mouthHeight * 0.85f,
                                        centerX,
                                        centerY - mouthHeight * 0.30f
                                    )

                                    cubicTo(
                                        centerX + halfWidth * 0.20f,
                                        centerY - mouthHeight * 0.85f,
                                        centerX + halfWidth * 0.60f,
                                        centerY - mouthHeight * 0.85f,
                                        centerX + halfWidth,
                                        centerY
                                    )

                                    cubicTo(
                                        centerX + halfWidth * 0.60f,
                                        centerY + mouthHeight * 0.85f,
                                        centerX + halfWidth * 0.20f,
                                        centerY + mouthHeight * 0.85f,
                                        centerX,
                                        centerY + mouthHeight * 0.30f
                                    )

                                    cubicTo(
                                        centerX - halfWidth * 0.20f,
                                        centerY + mouthHeight * 0.85f,
                                        centerX - halfWidth * 0.60f,
                                        centerY + mouthHeight * 0.85f,
                                        centerX - halfWidth,
                                        centerY
                                    )

                                    close()
                                }

                                drawPath(
                                    path = mouthPath,
                                    color = Color(0xFF49121F)
                                )

                                drawPath(
                                    path = mouthPath,
                                    color = Color(0xFFB65C70),
                                    style = Stroke(
                                        width = maxOf(1f, halfWidth * 0.07f)
                                    )
                                )
                            }
                        }
                    } else {
                        Text(
                            "Loading photograph...",
                            color = NikiWhite
                        )
                    }
                }

                "Video" -> {
                    key(selectedMedia?.uri) {
                        AndroidView(
                            factory = { ctx ->
                                VideoView(ctx).apply {
                                    setVideoURI(selectedMedia!!.uri)

                                    setOnPreparedListener { player ->
                                        player.isLooping = true
                                    }

                                    videoView = this
                                }
                            },
                            modifier = Modifier.fillMaxSize()
                        )
                    }
                }

                else -> {
                    Text(
                        "Import a photo or video to begin",
                        color = NikiWhite
                    )
                }
            }
        }

        Spacer(Modifier.height(10.dp))

        /*
         * PLAY, PAUSE AND STOP.
         */
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.Center,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Button(
                onClick = {
                    if (isPlaying) pausePlayback()
                    else playPlayback()
                },
                colors = ButtonDefaults.buttonColors(
                    containerColor = NikiPink
                )
            ) {
                Text(if (isPlaying) "Pause" else "Play")
            }

            Spacer(Modifier.width(8.dp))

            OutlinedButton(
                onClick = { stopPlayback() }
            ) {
                Text("Stop", color = NikiYellow)
            }
        }

        Spacer(Modifier.height(8.dp))

        /*
         * MEDIA AND EXPORT CONTROLS.
         */
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Button(
                onClick = {
                    mediaPicker.launch(
                        arrayOf("image/*", "video/*", "audio/*")
                    )
                },
                colors = ButtonDefaults.buttonColors(
                    containerColor = NikiYellow
                )
            ) {
                Text("Import Media", color = NikiBlack)
            }

            OutlinedButton(
                onClick = { removePicture() },
                enabled = selectedMedia?.type == "Image" ||
                    selectedMedia?.type == "Video"
            ) {
                Text("Remove Picture", color = NikiWhite)
            }

            OutlinedButton(
                onClick = { removeAudio() },
                enabled = audioUri != null
            ) {
                Text("Remove Audio", color = NikiWhite)
            }

            Button(
                onClick = { exportVideo() },
                enabled = !isExporting &&
                    mediaList.any { it.type == "Image" },
                colors = ButtonDefaults.buttonColors(
                    containerColor = NikiPink,
                    disabledContainerColor = Color.DarkGray
                )
            ) {
                Text(
                    if (isExporting) "Exporting..." else "Export Video",
                    color = NikiWhite
                )
            }
        }

        Spacer(Modifier.height(5.dp))

        Text(
            recordingMessage,
            color = if (isExporting) NikiYellow else NikiWhite,
            fontSize = 11.sp
        )

        Spacer(Modifier.height(8.dp))

        /*
         * PROJECT TIMELINE.
         */
        Text(
            "PROJECT TIMELINE",
            color = NikiYellow,
            fontWeight = FontWeight.Bold
        )

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState())
        ) {
            mediaList.forEach { item ->
                Card(
                    modifier = Modifier
                        .padding(4.dp)
                        .width(105.dp)
                        .clickable {
                            if (item.type == "Audio") {
                                audioUri = item.uri
                                recordingMessage = "Audio selected."
                            } else {
                                pausePlayback()
                                selectedMedia = item
                            }
                        },
                    colors = CardDefaults.cardColors(
                        containerColor = if (selectedMedia == item) {
                            NikiPink
                        } else {
                            NikiPanel
                        }
                    )
                ) {
                    Column(
                        modifier = Modifier.padding(8.dp)
                    ) {
                        Text(
                            item.type,
                            color = NikiYellow,
                            fontWeight = FontWeight.Bold
                        )

                        Text(
                            item.name,
                            color = NikiWhite,
                            fontSize = 10.sp
                        )
                    }
                }
            }
        }

        Spacer(Modifier.height(8.dp))

        /*
         * EDITING TOOL SELECTOR.
         */
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            listOf(
                "Media",
                "Audio",
                "Lip Sync",
                "Body Motion",
                "Effects"
            ).forEach { tool ->
                FilterChip(
                    selected = selectedTool == tool,
                    onClick = { selectedTool = tool },
                    label = { Text(tool) },
                    colors = FilterChipDefaults.filterChipColors(
                        selectedContainerColor = NikiPink,
                        selectedLabelColor = NikiWhite
                    )
                )
            }
        }

        Spacer(Modifier.height(8.dp))

        /*
         * TOOL WORKSPACE.
         */
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(max = 230.dp)
                .clip(RoundedCornerShape(14.dp))
                .background(NikiPanel)
                .padding(12.dp)
                .verticalScroll(rememberScrollState())
        ) {
            when (selectedTool) {
                "Media" -> {
                    Text(
                        "MEDIA LIBRARY",
                        color = NikiYellow,
                        fontWeight = FontWeight.Bold
                    )

                    Button(
                        onClick = {
                            mediaPicker.launch(
                                arrayOf("image/*", "video/*", "audio/*")
                            )
                        }
                    ) {
                        Text("Import Photos, Videos or Audio")
                    }

                    Text(
                        "All imported pictures are included in the slideshow export in timeline order. Each picture displays for five seconds.",
                        color = NikiWhite,
                        fontSize = 12.sp
                    )
                }

                "Audio" -> {
                    Text(
                        "AUDIO STUDIO",
                        color = NikiYellow,
                        fontWeight = FontWeight.Bold
                    )

                    Button(
                        onClick = {
                            audioPicker.launch(arrayOf("audio/*"))
                        }
                    ) {
                        Text("Import Audio")
                    }

                    Row(
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Button(
                            onClick = { beginRecording() },
                            enabled = !isRecording
                        ) {
                            Text("Record Voice-over")
                        }

                        Button(
                            onClick = { finishRecording() },
                            enabled = isRecording
                        ) {
                            Text("Stop Recording")
                        }
                    }

                    Text(
                        recordingMessage,
                        color = NikiWhite,
                        fontSize = 12.sp
                    )

                    if (audioUri != null) {
                        Text(
                            "Audio is ready to be included in your exported video.",
                            color = NikiYellow,
                            fontSize = 12.sp
                        )
                    }
                }

                "Lip Sync" -> {
                    Text(
                        "NIKI LIP SYNC",
                        color = NikiYellow,
                        fontWeight = FontWeight.Bold
                    )

                    Text(
                        "Detected people: $detectedPeopleCount",
                        color = NikiWhite
                    )

                    if (detectedPeopleCount > 1) {
                        Text(
                            "Choose the person who is speaking:",
                            color = NikiWhite
                        )

                        Row(
                            modifier = Modifier.horizontalScroll(
                                rememberScrollState()
                            )
                        ) {
                            repeat(detectedPeopleCount) { index ->
                                FilterChip(
                                    selected = selectedPersonIndex == index,
                                    onClick = {
                                        selectedPersonIndex = index
                                    },
                                    label = {
                                        Text("Person ${index + 1}")
                                    }
                                )

                                Spacer(Modifier.width(5.dp))
                            }
                        }
                    }

                    Text(
                        "Mouth position X",
                        color = NikiWhite
                    )

                    Slider(
                        value = mouthPosition.x.coerceIn(0f, 1f),
                        onValueChange = {
                            mouthPosition = mouthPosition.copy(x = it)
                        }
                    )

                    Text(
                        "Mouth position Y",
                        color = NikiWhite
                    )

                    Slider(
                        value = mouthPosition.y.coerceIn(0f, 1f),
                        onValueChange = {
                            mouthPosition = mouthPosition.copy(y = it)
                        }
                    )

                    Text(
                        "Mouth width",
                        color = NikiWhite
                    )

                    Slider(
                        value = mouthPosition.width.coerceIn(0.008f, 0.12f),
                        onValueChange = {
                            mouthPosition = mouthPosition.copy(width = it)
                        },
                        valueRange = 0.008f..0.12f
                    )

                    Text(
                        "Mouth opening: ${(mouthOpenness * 100).toInt()}%",
                        color = NikiYellow
                    )

                    Text(
                        "The preview mouth responds to audio waveform amplitude when the visualizer is available.",
                        color = NikiWhite,
                        fontSize = 11.sp
                    )
                }

                "Body Motion" -> {
                    Text(
                        "NIKI PHOTO ANIMATION",
                        color = NikiYellow,
                        fontWeight = FontWeight.Bold
                    )

                    if (photoRig != null) {
                        Text(
                            "Choose a movement. The same movement is shown in the main photo preview.",
                            color = NikiWhite,
                            fontSize = 11.sp
                        )

                        Row(
                            modifier = Modifier.horizontalScroll(
                                rememberScrollState()
                            ),
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            listOf(
                                "idle",
                                "wave",
                                "walk",
                                "nod",
                                "point"
                            ).forEach { motion ->
                                FilterChip(
                                    selected = selectedPhotoMotion == motion,
                                    onClick = {
                                        selectedPhotoMotion = motion
                                        photoMotionElapsedMs = 0L
                                        photoMotionPlaying = true
                                    },
                                    label = {
                                        Text(
                                            motion.replaceFirstChar {
                                                it.uppercase()
                                            }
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
                                    photoMotionPlaying =
                                        !photoMotionPlaying
                                }
                            ) {
                                Text(
                                    if (photoMotionPlaying) "Pause"
                                    else "Play"
                                )
                            }

                            OutlinedButton(
                                onClick = {
                                    photoMotionElapsedMs = 0L
                                    photoMotionPlaying = false
                                }
                            ) {
                                Text("Reset")
                            }
                        }

                        Text(
                            "Speed ${(photoMotionSpeed * 100).toInt()}%",
                            color = NikiWhite
                        )

                        Slider(
                            value = photoMotionSpeed,
                            onValueChange = {
                                photoMotionSpeed = it
                            },
                            valueRange = 0.5f..2f
                        )

                        Text(
                            "Intensity ${(photoMotionIntensity * 100).toInt()}%",
                            color = NikiWhite
                        )

                        Slider(
                            value = photoMotionIntensity,
                            onValueChange = {
                                photoMotionIntensity = it
                            },
                            valueRange = 0.25f..1.5f
                        )

                        Text(
                            "${photoRig.people.sumOf { person ->
                                person.characterRig
                                    ?.limbLayers
                                    ?.allLayers
                                    ?.count { layer ->
                                        layer.isVisible &&
                                            !layer.bitmap.isRecycled
                                    } ?: 0
                            }} independent body layers available.",
                            color = NikiYellow,
                            fontSize = 11.sp
                        )
                    } else {
                        Text(
                            "Import a photograph and wait for Auto Rig to finish.",
                            color = NikiWhite,
                            fontSize = 12.sp
                        )
                    }
                }

                "Effects" -> {
                    Text(
                        "EFFECTS",
                        color = NikiYellow,
                        fontWeight = FontWeight.Bold
                    )

                    Slider(
                        value = effectStrength,
                        onValueChange = {
                            effectStrength = it
                        },
                        valueRange = 0f..1f
                    )

                    Text(
                        "Effect intensity: ${(effectStrength * 100).toInt()}%",
                        color = NikiWhite
                    )

                    Text(
                        "This control is still a preview setting; it does not render an effect into the exported video.",
                        color = NikiWhite,
                        fontSize = 11.sp
                    )
                }
            }
        }
    }
}

private var lastNikiRecordingFile: File? = null
