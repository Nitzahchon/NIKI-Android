package com.niki.app

import android.graphics.Bitmap
import kotlin.math.max
import kotlin.math.min

/**
 * Builds the two image plates required by photographic body animation:
 * 1) a background plate with the extracted movable limbs inpainted;
 * 2) a complete foreground cutout with those same movable pixels removed.
 *
 * The same alpha-mask rule is used for both plates. This prevents the original
 * limb from being visible underneath its animated copy.
 */
object NikiBackgroundReconstructor {

    fun createStationaryForeground(
        foreground: Bitmap,
        layers: List<NikiLimbLayer>
    ): Bitmap {
        require(!foreground.isRecycled) { "Foreground bitmap is recycled." }
        val output = foreground.copy(Bitmap.Config.ARGB_8888, true)
            ?: throw IllegalStateException("Could not copy foreground bitmap.")
        val width = output.width
        val height = output.height
        val pixels = IntArray(width * height)
        output.getPixels(pixels, 0, width, 0, 0, width, height)

        for (layer in layers) {
            val bitmap = layer.bitmap
            if (!layer.isVisible || bitmap.isRecycled) continue
            val left = layer.imageLeft
            val top = layer.imageTop
            val right = min(width, left + bitmap.width)
            val bottom = min(height, top + bitmap.height)
            val x0 = max(0, left)
            val y0 = max(0, top)
            if (x0 >= right || y0 >= bottom) continue

            val layerPixels = IntArray(bitmap.width * bitmap.height)
            bitmap.getPixels(layerPixels, 0, bitmap.width, 0, 0, bitmap.width, bitmap.height)
            for (y in y0 until bottom) {
                val ly = y - top
                for (x in x0 until right) {
                    val lx = x - left
                    val alpha = (layerPixels[ly * bitmap.width + lx] ushr 24) and 0xFF
                    if (alpha > MASK_ALPHA_THRESHOLD) {
                        pixels[y * width + x] = 0x00000000
                    }
                }
            }
        }

        output.setPixels(pixels, 0, width, 0, 0, width, height)
        return output
    }

    /**
     * Fills the pixels occupied by movable limbs using the nearest available
     * surrounding photograph pixels. This is a conservative local inpaint,
     * not AI scene reconstruction; it avoids leaving the old limbs in place.
     */
    fun reconstruct(source: Bitmap, layers: NikiBodyRigLayers): Bitmap {
        require(!source.isRecycled) { "Source bitmap is recycled." }
        val width = source.width
        val height = source.height
        val output = source.copy(Bitmap.Config.ARGB_8888, true)
            ?: throw IllegalStateException("Could not copy source bitmap.")
        val pixels = IntArray(width * height)
        output.getPixels(pixels, 0, width, 0, 0, width, height)
        val hole = ByteArray(width * height)
        var minX = width
        var minY = height
        var maxX = -1
        var maxY = -1

        for (layer in layers.allLayers) {
            val bitmap = layer.bitmap
            if (!layer.isVisible || bitmap.isRecycled) continue
            val left = layer.imageLeft
            val top = layer.imageTop
            val x0 = max(0, left)
            val y0 = max(0, top)
            val x1 = min(width, left + bitmap.width)
            val y1 = min(height, top + bitmap.height)
            if (x0 >= x1 || y0 >= y1) continue
            val layerPixels = IntArray(bitmap.width * bitmap.height)
            bitmap.getPixels(layerPixels, 0, bitmap.width, 0, 0, bitmap.width, bitmap.height)
            for (y in y0 until y1) {
                val ly = y - top
                for (x in x0 until x1) {
                    val lx = x - left
                    val alpha = (layerPixels[ly * bitmap.width + lx] ushr 24) and 0xFF
                    if (alpha > MASK_ALPHA_THRESHOLD) {
                        hole[y * width + x] = 1
                        minX = min(minX, x); minY = min(minY, y)
                        maxX = max(maxX, x); maxY = max(maxY, y)
                    }
                }
            }
        }

        if (maxX < minX || maxY < minY) return output

        // Multi-source breadth-first inpainting. Each hole pixel receives the
        // colour of the nearest non-hole boundary pixel. A compact integer
        // queue is sized only to the number of masked pixels.
        var holeCount = 0
        for (value in hole) if (value != 0.toByte()) holeCount++
        if (holeCount == 0) return output

        val queue = IntArray(holeCount)
        var head = 0
        var tail = 0

        fun seedIfHole(holeIndex: Int, sourceIndex: Int) {
            if (hole[holeIndex].toInt() == 1) {
                pixels[holeIndex] = pixels[sourceIndex]
                hole[holeIndex] = 2
                queue[tail++] = holeIndex
            }
        }

        // Seed all masked pixels that touch an unmasked pixel.
        for (y in minY..maxY) for (x in minX..maxX) {
            val i = y * width + x
            if (hole[i].toInt() != 1) continue
            if (x > 0 && hole[i - 1].toInt() == 0) seedIfHole(i, i - 1)
            else if (x + 1 < width && hole[i + 1].toInt() == 0) seedIfHole(i, i + 1)
            else if (y > 0 && hole[i - width].toInt() == 0) seedIfHole(i, i - width)
            else if (y + 1 < height && hole[i + width].toInt() == 0) seedIfHole(i, i + width)
        }

        while (head < tail) {
            val i = queue[head++]
            val x = i % width
            val y = i / width
            if (x > 0) {
                val n = i - 1
                if (hole[n].toInt() == 1) {
                    hole[n] = 2; pixels[n] = pixels[i]; queue[tail++] = n
                }
            }
            if (x + 1 < width) {
                val n = i + 1
                if (hole[n].toInt() == 1) {
                    hole[n] = 2; pixels[n] = pixels[i]; queue[tail++] = n
                }
            }
            if (y > 0) {
                val n = i - width
                if (hole[n].toInt() == 1) {
                    hole[n] = 2; pixels[n] = pixels[i]; queue[tail++] = n
                }
            }
            if (y + 1 < height) {
                val n = i + width
                if (hole[n].toInt() == 1) {
                    hole[n] = 2; pixels[n] = pixels[i]; queue[tail++] = n
                }
            }
        }

        output.setPixels(pixels, 0, width, 0, 0, width, height)
        return output
    }


    private const val MASK_ALPHA_THRESHOLD = 0
}
