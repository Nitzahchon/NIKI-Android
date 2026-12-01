
package com.niki.app

import android.content.ContentValues
import android.content.Context
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import androidx.media3.common.C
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

        if (transformer != null) {
            onError("A video export is already in progress.")
            return
        }

        var outputFile: File? = null

        try {
            // Create one five-second video item for each imported picture.
            val imageItems: List<EditedMediaItem> = imageUris.map { uri ->
                val mediaItem = MediaItem.Builder()
                    .setUri(uri)
                    .setImageDurationMs(5_000)
                    .build()

                EditedMediaItem.Builder(mediaItem)
                    .setFrameRate(30)
                    .build()
            }

            // Explicitly declare this sequence as video.
            val videoSequence = EditedMediaItemSequence.Builder(
                setOf(C.TRACK_TYPE_VIDEO)
            )
                .addItems(imageItems)
                .build()

            val sequences = mutableListOf(videoSequence)

            // Add the selected audio as a separate audio sequence.
            if (audioUri != null) {
                val audioMediaItem = MediaItem.Builder()
                    .setUri(audioUri)
                    .build()

                val editedAudio = EditedMediaItem.Builder(audioMediaItem)
                    .build()

                val audioSequence = EditedMediaItemSequence.Builder(
                    setOf(C.TRACK_TYPE_AUDIO)
                )
                    .addItems(listOf(editedAudio))
                    .build()

                sequences.add(audioSequence)
            }

            val composition = Composition.Builder(sequences).build()

            outputFile = File(
                appContext.cacheDir,
                "niki_export_${System.currentTimeMillis()}.mp4"
            )

            val exportOutput = outputFile

            transformer = Transformer.Builder(appContext)
                .addListener(
                    object : Transformer.Listener {

                        override fun onCompleted(
                            composition: Composition,
                            exportResult: ExportResult
                        ) {
                            try {
                                if (!exportOutput.exists() ||
                                    exportOutput.length() == 0L
                                ) {
                                    throw IllegalStateException(
                                        "The exported video file is empty."
                                    )
                                }

                                val savedUri = saveToMovies(exportOutput)

                                exportOutput.delete()
                                transformer = null

                                onComplete(savedUri)

                            } catch (e: Exception) {
                                exportOutput.delete()
                                transformer = null

                                onError(
                                    e.message
                                        ?: "Could not save the exported video."
                                )
                            }
                        }

                        override fun onError(
                            composition: Composition,
                            exportResult: ExportResult,
                            exportException: ExportException
                        ) {
                            exportOutput.delete()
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
                exportOutput.absolutePath
            )

        } catch (e: Exception) {
            outputFile?.delete()
            transformer = null

            onError(
                e.message ?: "Unable to start video export."
            )
        }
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

            } catch (e: Exception) {
                resolver.delete(uri, null, null)
                throw e
            }
        }

        // Android versions below 10: use the app-specific Movies directory.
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
