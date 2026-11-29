
package com.niki.app

import android.graphics.Bitmap
import kotlin.math.max
import kotlin.math.min

/**
 * Creates a background plate by removing extracted limb pixels
 * from the original photograph and filling the resulting gaps.
 *
 * This is a lightweight local inpainting approximation.
 * It does not recover details that were completely hidden
 * behind the original person's arms or legs.
 */
object NikiBackgroundReconstructor {

    /**
     * Reconstructs the photograph behind the extracted limbs.
     *
     * @param source Original photograph.
     * @param layers Extracted limb layers with original image positions.
     * @return A new bitmap with limb regions removed and filled.
     */
    fun reconstruct(
        source: Bitmap,
        layers: NikiBodyRigLayers
    ): Bitmap {

        val width = source.width
        val height = source.height
        val pixelCount = width * height

        require(width > 0 && height > 0) {
            "Source photograph has invalid dimensions."
        }

        val output = Bitmap.createBitmap(
            width,
            height,
            Bitmap.Config.ARGB_8888
        )

        val pixels = IntArray(pixelCount)

        source.getPixels(
            pixels,
            0,
            width,
            0,
            0,
            width,
            height
        )

        // Identify pixels occupied by the extracted limb layers.
        val holeMask = BooleanArray(pixelCount)

        for (layer in layers.allLayers) {

            if (!layer.isVisible) continue

            val limb = layer.bitmap

            val limbWidth = limb.width
            val limbHeight = limb.height

            if (limbWidth <= 0 || limbHeight <= 0) continue

            val limbPixels = IntArray(limbWidth * limbHeight)

            limb.getPixels(
                limbPixels,
                0,
                limbWidth,
                0,
                0,
                limbWidth,
                limbHeight
            )

            val startX = max(0, layer.imageLeft)
            val startY = max(0, layer.imageTop)

            val endX = min(
                width,
                layer.imageLeft + limbWidth
            )

            val endY = min(
                height,
                layer.imageTop + limbHeight
            )

            if (startX >= endX || startY >= endY) continue

            for (imageY in startY until endY) {
                for (imageX in startX until endX) {

                    val localX = imageX - layer.imageLeft
                    val localY = imageY - layer.imageTop

                    val localIndex =
                        localY * limbWidth + localX

                    val alpha =
                        (limbPixels[localIndex] ushr 24) and 0xFF

                    if (alpha >= MIN_LIMB_ALPHA) {
                        holeMask[imageY * width + imageX] = true
                    }
                }
            }
        }

        // If there are no extracted limb pixels, return a copy.
        if (!holeMask.any { it }) {
            output.setPixels(
                pixels,
                0,
                width,
                0,
                0,
                width,
                height
            )
            return output
        }

        /*
         * Multi-source breadth-first filling.
         *
         * Start from pixels immediately outside the removed limbs.
         * Their colors are propagated into the masked regions.
         */
        val filled = BooleanArray(pixelCount)
        val queue = IntArray(pixelCount)
        var queueHead = 0
        var queueTail = 0

        // Find all non-masked pixels bordering a masked pixel.
        for (y in 0 until height) {
            for (x in 0 until width) {

                val index = y * width + x

                if (holeMask[index]) continue

                var bordersHole = false

                for (dy in -1..1) {
                    for (dx in -1..1) {

                        if (dx == 0 && dy == 0) continue

                        val nx = x + dx
                        val ny = y + dy

                        if (
                            nx !in 0 until width ||
                            ny !in 0 until height
                        ) {
                            continue
                        }

                        if (holeMask[ny * width + nx]) {
                            bordersHole = true
                            break
                        }
                    }

                    if (bordersHole) break
                }

                if (bordersHole) {
                    filled[index] = true
                    queue[queueTail++] = index
                }
            }
        }

        // Spread neighboring colors into the removed limb regions.
        while (queueHead < queueTail) {

            val currentIndex = queue[queueHead++]

            val x = currentIndex % width
            val y = currentIndex / width

            for (dy in -1..1) {
                for (dx in -1..1) {

                    if (dx == 0 && dy == 0) continue

                    val nx = x + dx
                    val ny = y + dy

                    if (
                        nx !in 0 until width ||
                        ny !in 0 until height
                    ) {
                        continue
                    }

                    val nextIndex = ny * width + nx

                    if (
                        !holeMask[nextIndex] ||
                        filled[nextIndex]
                    ) {
                        continue
                    }

                    pixels[nextIndex] = pixels[currentIndex]
                    filled[nextIndex] = true

                    if (queueTail < pixelCount) {
                        queue[queueTail++] = nextIndex
                    }
                }
            }
        }

        // Smooth only the reconstructed pixels to reduce hard edges.
        repeat(SMOOTHING_PASSES) {

            val previous = pixels.copyOf()

            for (y in 0 until height) {
                for (x in 0 until width) {

                    val index = y * width + x

                    if (!holeMask[index]) continue

                    var red = 0
                    var green = 0
                    var blue = 0
                    var alpha = 0
                    var samples = 0

                    for (dy in -1..1) {
                        for (dx in -1..1) {

                            val nx = x + dx
                            val ny = y + dy

                            if (
                                nx !in 0 until width ||
                                ny !in 0 until height
                            ) {
                                continue
                            }

                            val color =
                                previous[ny * width + nx]

                            alpha += (color ushr 24) and 0xFF
                            red += (color shr 16) and 0xFF
                            green += (color shr 8) and 0xFF
                            blue += color and 0xFF

                            samples++
                        }
                    }

                    if (samples > 0) {
                        pixels[index] =
                            ((alpha / samples) shl 24) or
                            ((red / samples) shl 16) or
                            ((green / samples) shl 8) or
                            (blue / samples)
                    }
                }
            }
        }

        output.setPixels(
            pixels,
            0,
            width,
            0,
            0,
            width,
            height
        )

        return output
    }

    private const val MIN_LIMB_ALPHA = 32
    private const val SMOOTHING_PASSES = 2
}
