
package com.niki.app

import android.content.ContentValues
import android.content.Context
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import androidx.media3.common.MediaItem
import androidx.media3.common.util.UnstableApi
import androidx.media3.transformer.Composition
import androidx.media3.transformer.EditedMediaItem
import androidx.media3.transformer.EditedMediaItemSequence
import androidx.media3.transformer.ExportException
import androidx.media3.transformer.ExportResult
import androidx.media3.transformer.Transformer
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@UnstableApi
class NikiVideoExporter(context: Context) {

    private val appContext = context.applicationContext
    private var transformer: Transformer? = null

    /**
     * Existing still-image export.
     * Retained for compatibility with existing MainActivity calls.
     */
    fun export(
        imageUris: List<Uri>,
        audioUri: Uri?,
        onComplete: (Uri) -> Unit,
        onError: (String) -> Unit
    ) {
        if (imageUris.isEmpty()) {
            onError("Please import at least one picture.")
            return
        }

        val files = imageUris.mapNotNull { uri ->
            try {
                val file = File(
                    appContext.cacheDir,
                    "niki_frame_${System.nanoTime()}.jpg"
                )

                appContext.contentResolver.openInputStream(uri)?.use {
                    input -> file.outputStream().use(input::copyTo)
                }

                file.takeIf { it.exists() && it.length() > 0L }
            } catch (_: Exception) {
                null
            }
        }

        if (files.isEmpty()) {
            onError("Could not read the imported pictures.")
            return
        }

        exportRenderedFrames(
            frameFiles = files,
            audioUri = audioUri,
            frameDurationMs = 5_000L,
            onComplete = { uri ->
                files.forEach { it.delete() }
                onComplete(uri)
            },
            onError = { error ->
                files.forEach { it.delete() }
                onError(error)
            }
        )
    }

    /**
     * Exports pre-rendered animation frames.
     *
     * Each frame must already contain:
     * - The stationary reconstructed background.
     * - The independently animated character body parts.
     * - The NIKI mouth overlay for that frame.
     *
     * Audio is placed in a parallel composition sequence.
     */
    fun exportRenderedFrames(
        frameFiles: List<File>,
        audioUri: Uri?,
        frameDurationMs: Long = 33L,
        onComplete: (Uri) -> Unit,
        onError: (String) -> Unit
    ) {
        if (frameFiles.isEmpty()) {
            onError("No rendered animation frames were supplied.")
            return
        }

        if (transformer != null) {
            onError("A video export is already in progress.")
            return
        }

        if (frameFiles.any { !it.exists() || it.length() == 0L }) {
            onError("One or more animation frames are missing or empty.")
            return
        }

        var outputFile: File? = null

        try {
            val frameDuration = frameDurationMs.coerceIn(16L, 1000L)

            val frameItems = frameFiles.map { file ->
                val item = MediaItem.Builder()
                    .setUri(Uri.fromFile(file))
                    .setImageDurationMs(frameDuration)
                    .build()

                EditedMediaItem.Builder(item)
                    .setFrameRate(30)
                    .build()
            }

            val videoSequence =
                EditedMediaItemSequence.Builder(frameItems).build()

            val sequences = mutableListOf(videoSequence)

            if (audioUri != null) {
                val audioItem = MediaItem.Builder()
                    .setUri(audioUri)
                    .build()

                val editedAudio = EditedMediaItem.Builder(
                    audioItem
                ).build()

                val audioSequence =
                    EditedMediaItemSequence.Builder(
                        listOf(editedAudio)
                    ).build()

                sequences.add(audioSequence)
            }

            val composition = Composition.Builder(sequences).build()

            outputFile = File(
                appContext.cacheDir,
                "niki_animation_${System.currentTimeMillis()}.mp4"
            )

            val destination = outputFile

            transformer = Transformer.Builder(appContext)
                .addListener(
                    object : Transformer.Listener {

                        override fun onCompleted(
                            composition: Composition,
                            exportResult: ExportResult
                        ) {
                            try {
                                if (!destination.exists() ||
                                    destination.length() == 0L
                                ) {
                                    throw IllegalStateException(
                                        "The exported video is empty."
                                    )
                                }

                                val savedUri = saveToMovies(destination)

                                destination.delete()
                                transformer = null
                                onComplete(savedUri)

                            } catch (error: Exception) {
                                destination.delete()
                                transformer = null

                                onError(
                                    error.message
                                        ?: "Could not save the exported video."
                                )
                            }
                        }

                        override fun onError(
                            composition: Composition,
                            exportResult: ExportResult,
                            exportException: ExportException
                        ) {
                            destination.delete()
                            transformer = null

                            onError(
                                exportException.message
                                    ?: "Video export failed."
                            )
                        }
                    }
                )
                .build()

            transformer?.start(
                composition,
                destination.absolutePath
            )

        } catch (error: Exception) {
            outputFile?.delete()
            transformer = null

            onError(
                error.message ?: "Unable to start video export."
            )
        }
    }

    fun cancelExport() {
        try {
            transformer?.cancel()
        } catch (_: Exception) {
        }

        transformer = null
    }

    private fun saveToMovies(sourceFile: File): Uri {
        val timestamp = SimpleDateFormat(
            "yyyyMMdd_HHmmss",
            Locale.US
        ).format(Date())

        val fileName = "NIKI_$timestamp.mp4"

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val values = ContentValues().apply {
                put(MediaStore.Video.Media.DISPLAY_NAME, fileName)
                put(MediaStore.Video.Media.MIME_TYPE, "video/mp4")
                put(
                    MediaStore.Video.Media.RELATIVE_PATH,
                    "${Environment.DIRECTORY_MOVIES}/NIKI"
                )
                put(MediaStore.Video.Media.IS_PENDING, 1)
            }

            val resolver = appContext.contentResolver

            val uri = resolver.insert(
                MediaStore.Video.Media.EXTERNAL_CONTENT_URI,
                values
            ) ?: throw IllegalStateException(
                "Could not create the video in Movies/NIKI."
            )

            try {
                resolver.openOutputStream(uri)?.use { output ->
                    sourceFile.inputStream().use { input ->
                        input.copyTo(output)
                    }
                } ?: throw IllegalStateException(
                    "Could not open the output video."
                )

                val completedValues = ContentValues().apply {
                    put(MediaStore.Video.Media.IS_PENDING, 0)
                }

                resolver.update(uri, completedValues, null, null)
                return uri

            } catch (error: Exception) {
                resolver.delete(uri, null, null)
                throw error
            }
        }

        val moviesDirectory = File(
            appContext.getExternalFilesDir(
                Environment.DIRECTORY_MOVIES
            ) ?: appContext.filesDir,
            "NIKI"
        )

        if (!moviesDirectory.exists() &&
            !moviesDirectory.mkdirs()
        ) {
            throw IllegalStateException(
                "Could not create the NIKI Movies folder."
            )
        }

        val destination = File(moviesDirectory, fileName)
        sourceFile.copyTo(destination, overwrite = true)

        return Uri.fromFile(destination)
    }
}
