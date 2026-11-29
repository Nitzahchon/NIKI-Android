
package com.niki.app

import android.graphics.Bitmap
import com.google.android.gms.tasks.Task
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.segmentation.Segmentation
import com.google.mlkit.vision.segmentation.SegmentationMask
import com.google.mlkit.vision.segmentation.selfie.SelfieSegmenterOptions
import java.nio.ByteOrder
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlinx.coroutines.suspendCancellableCoroutine

data class NikiPhotoSegmentationResult(
    val foregroundCutout: Bitmap,
    val foregroundMask: Bitmap,
    val originalImage: Bitmap,
    val width: Int,
    val height: Int
)

object NikiPhotoSegmentation {

    /**
     * Separates the detected foreground person from the source photograph.
     *
     * The returned foregroundCutout has transparent background pixels.
     * originalImage is retained unchanged.
     */
    suspend fun segment(
        source: Bitmap
    ): NikiPhotoSegmentationResult {

        require(source.width >= 256 && source.height >= 256) {
            "The photograph must be at least 256 x 256 pixels."
        }

        val options = SelfieSegmenterOptions.Builder()
            .setDetectorMode(SelfieSegmenterOptions.SINGLE_IMAGE_MODE)
            .build()

        val segmenter = Segmentation.getClient(options)

        try {
            val input = InputImage.fromBitmap(source, 0)
            val mask = segmenter.process(input).awaitResult()

            return createCutout(source, mask)

        } finally {
            segmenter.close()
        }
    }

    private fun createCutout(
        source: Bitmap,
        mask: SegmentationMask
    ): NikiPhotoSegmentationResult {

        val maskWidth = mask.width
        val maskHeight = mask.height

        require(maskWidth > 0 && maskHeight > 0) {
            "The segmentation model returned an invalid mask."
        }

        val confidenceBuffer = mask.buffer
            .duplicate()
            .order(ByteOrder.nativeOrder())

        val sourcePixels = IntArray(source.width * source.height)
        source.getPixels(
            sourcePixels,
            0,
            source.width,
            0,
            0,
            source.width,
            source.height
        )

        val outputPixels = IntArray(sourcePixels.size)
        val maskPixels = IntArray(sourcePixels.size)

        for (y in 0 until source.height) {
            val maskY = (
                y.toFloat() * maskHeight / source.height
            ).toInt().coerceIn(0, maskHeight - 1)

            for (x in 0 until source.width) {
                val maskX = (
                    x.toFloat() * maskWidth / source.width
                ).toInt().coerceIn(0, maskWidth - 1)

                val maskIndex = maskY * maskWidth + maskX
                val confidence = confidenceBuffer.getFloat(
                    maskIndex * Float.SIZE_BYTES
                ).coerceIn(0f, 1f)

                // Soft alpha edges help reduce harsh cutout borders.
                val alpha = (
                    ((confidence - 0.10f) / 0.80f) * 255f
                ).toInt().coerceIn(0, 255)

                val index = y * source.width + x
                val originalPixel = sourcePixels[index]

                outputPixels[index] =
                    (originalPixel and 0x00FFFFFF) or (alpha shl 24)

                maskPixels[index] =
                    (0xFF shl 24) or
                    (alpha shl 16) or
                    (alpha shl 8) or
                    alpha
            }
        }

        val foreground = Bitmap.createBitmap(
            source.width,
            source.height,
            Bitmap.Config.ARGB_8888
        )

        foreground.setPixels(
            outputPixels,
            0,
            source.width,
            0,
            0,
            source.width,
            source.height
        )

        val foregroundMask = Bitmap.createBitmap(
            source.width,
            source.height,
            Bitmap.Config.ARGB_8888
        )

        foregroundMask.setPixels(
            maskPixels,
            0,
            source.width,
            0,
            0,
            source.width,
            source.height
        )

        return NikiPhotoSegmentationResult(
            foregroundCutout = foreground,
            foregroundMask = foregroundMask,
            originalImage = source,
            width = source.width,
            height = source.height
        )
    }

    private suspend fun <T> Task<T>.awaitResult(): T =
        suspendCancellableCoroutine { continuation ->

            addOnSuccessListener { result ->
                if (continuation.isActive) {
                    continuation.resume(result)
                }
            }

            addOnFailureListener { error ->
                if (continuation.isActive) {
                    continuation.resumeWithException(error)
                }
            }

            addOnCanceledListener {
                continuation.cancel()
            }
        }
}
