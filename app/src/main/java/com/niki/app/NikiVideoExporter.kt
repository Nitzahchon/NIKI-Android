
package com.niki.app

import android.content.ContentValues
import android.content.Context
import android.media.MediaScannerConnection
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
import java.io.FileInputStream
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@UnstableApi
class NikiVideoExporter(context: Context) {

    private val appContext = context.applicationContext
    private var transformer: Transformer? = null
    private var temporaryOutput: File? = null

    companion object {
        private const val IMAGE_DURATION_MS = 5_000L
        private const val OUTPUT_FRAME_RATE = 30
    }

    fun export(
        imageUris: List<Uri>,
        audioUri: Uri?,
        onComplete: (Uri) -> Unit,
        onError: (String) -> Unit
    ) {
        if (imageUris.isEmpty()) {
            onError("Add at least one picture before exporting.")
            return
        }

        if (transformer != null) {
            onError("An export is already running.")
            return
        }

        try {
            val imageItems = imageUris.map { imageUri ->
                val mediaItem = MediaItem.Builder()
                    .setUri(imageUri)
                    .setImageDurationMs(IMAGE_DURATION_MS)
                    .build()

                EditedMediaItem.Builder(mediaItem)
                    .setFrameRate(OUTPUT_FRAME_RATE)
                    .build()
            }

            val videoSequence =
                EditedMediaItemSequence.withVideoFrom(imageItems)

            val sequences = mutableListOf(videoSequence)

            if (audioUri != null) {
                val slideshowDurationMs =
                    IMAGE_DURATION_MS * imageUris.size

                val audioMediaItem = MediaItem.Builder()
                    .setUri(audioUri)
                    .setClippingConfiguration(
                        MediaItem.ClippingConfiguration.Builder()
                            .setEndPositionMs(slideshowDurationMs)
                            .build()
                    )
                    .build()

                val audioEditedItem =
                    EditedMediaItem.Builder(audioMediaItem).build()

                sequences.add(
                    EditedMediaItemSequence.withAudioFrom(
                        listOf(audioEditedItem)
                    )
                )
            }

            val composition = Composition.Builder(sequences).build()

            val outputDirectory = File(
                appContext.cacheDir,
                "niki_exports"
            )

            if (!outputDirectory.exists()) {
                outputDirectory.mkdirs()
            }

            val outputFile = File(
                outputDirectory,
                "NIKI_${System.currentTimeMillis()}.mp4"
            )

            temporaryOutput = outputFile

            val newTransformer = Transformer.Builder(appContext)
                .addListener(object : Transformer.Listener {

                    override fun onCompleted(
                        composition: Composition,
                        exportResult: ExportResult
                    ) {
                        try {
                            val savedUri = saveToMovies(outputFile)
                            outputFile.delete()
                            temporaryOutput = null
                            transformer = null
                            onComplete(savedUri)
                        } catch (exception: Exception) {
                            outputFile.delete()
                            temporaryOutput = null
                            transformer = null
                            onError(
                                exception.message
                                    ?: "The video was created but could not be saved."
                            )
                        }
                    }

                    override fun onError(
                        composition: Composition,
                        exportResult: ExportResult,
                        exportException: ExportException
                    ) {
                        outputFile.delete()
                        temporaryOutput = null
                        transformer = null

                        onError(
                            exportException.message
                                ?: "NIKI could not export this video."
                        )
                    }
                })
                .build()

            transformer = newTransformer
            newTransformer.start(composition, outputFile.absolutePath)

        } catch (exception: Exception) {
            temporaryOutput?.delete()
            temporaryOutput = null
            transformer = null

            onError(
                exception.message ?: "Could not start video export."
            )
        }
    }

    private fun saveToMovies(sourceFile: File): Uri {
        if (!sourceFile.exists() || sourceFile.length() == 0L) {
            throw IllegalStateException("The exported video file is empty.")
        }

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
            val destinationUri = resolver.insert(
                MediaStore.Video.Media.EXTERNAL_CONTENT_URI,
                values
            ) ?: throw IllegalStateException(
                "Could not create the video in Movies."
            )

            try {
                val outputStream = resolver.openOutputStream(destinationUri)
                    ?: throw IllegalStateException(
                        "Could not open the exported video."
                    )

                outputStream.use { output ->
                    FileInputStream(sourceFile).use { input ->
                        input.copyTo(output)
                    }
                }

                val completedValues = ContentValues().apply {
                    put(MediaStore.Video.Media.IS_PENDING, 0)
                }

                resolver.update(
                    destinationUri,
                    completedValues,
                    null,
                    null
                )

                return destinationUri
            } catch (exception: Exception) {
                resolver.delete(destinationUri, null, null)
                throw exception
            }
        }

        val moviesDirectory = appContext.getExternalFilesDir(
            Environment.DIRECTORY_MOVIES
        ) ?: throw IllegalStateException(
            "The device storage is unavailable."
        )

        val nikiDirectory = File(moviesDirectory, "NIKI")

        if (!nikiDirectory.exists() && !nikiDirectory.mkdirs()) {
            throw IllegalStateException(
                "Could not create the NIKI video folder."
            )
        }

        val destinationFile = File(nikiDirectory, fileName)

        FileInputStream(sourceFile).use { input ->
            destinationFile.outputStream().use { output ->
                input.copyTo(output)
            }
        }

        MediaScannerConnection.scanFile(
            appContext,
            arrayOf(destinationFile.absolutePath),
            arrayOf("video/mp4"),
            null
        )

        return Uri.fromFile(destinationFile)
    }
}
