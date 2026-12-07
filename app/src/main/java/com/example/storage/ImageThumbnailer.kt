package com.example.storage

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import java.io.ByteArrayOutputStream
import java.io.InputStream

object ImageThumbnailer {

    fun createJpegThumbnail(
        openStream: () -> InputStream?,
        maxDimensionPx: Int = 256,
    ): ByteArray? {
        return runCatching {
            val boundsOpts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            openStream()?.use { BitmapFactory.decodeStream(it, null, boundsOpts) }
            val w = boundsOpts.outWidth
            val h = boundsOpts.outHeight
            if (w <= 0 || h <= 0 || w > 24_000 || h > 24_000 || w.toLong() * h.toLong() > 150_000_000L) {
                return@runCatching null
            }

            var sampleSize = 1
            while (w / sampleSize > maxDimensionPx * 2 || h / sampleSize > maxDimensionPx * 2) {
                sampleSize *= 2
            }

            val decodeOpts = BitmapFactory.Options().apply { inSampleSize = sampleSize }
            val decoded = openStream()?.use { BitmapFactory.decodeStream(it, null, decodeOpts) }
                ?: return@runCatching null

            val ratio = minOf(
                maxDimensionPx.toFloat() / decoded.width.coerceAtLeast(1),
                maxDimensionPx.toFloat() / decoded.height.coerceAtLeast(1),
                1f,
            )
            val scaled = if (ratio < 1f) {
                val tw = (decoded.width * ratio).toInt().coerceAtLeast(1)
                val th = (decoded.height * ratio).toInt().coerceAtLeast(1)
                Bitmap.createScaledBitmap(decoded, tw, th, true).also {
                    if (it !== decoded) decoded.recycle()
                }
            } else {
                decoded
            }

            val out = ByteArrayOutputStream()
            scaled.compress(Bitmap.CompressFormat.JPEG, 76, out)
            scaled.recycle()
            out.toByteArray()
        }.getOrNull()
    }

    fun renderFullJpeg(
        openStream: () -> InputStream?,
        maxDimensionPx: Int = 2400,
    ): ByteArray? {
        return runCatching {
            val boundsOpts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            openStream()?.use { BitmapFactory.decodeStream(it, null, boundsOpts) }
            val w = boundsOpts.outWidth
            val h = boundsOpts.outHeight
            if (w <= 0 || h <= 0 || w > 24_000 || h > 24_000 || w.toLong() * h.toLong() > 150_000_000L) {
                return@runCatching null
            }

            var sampleSize = 1
            while (w / sampleSize > maxDimensionPx * 2 || h / sampleSize > maxDimensionPx * 2) {
                sampleSize *= 2
            }

            val decodeOpts = BitmapFactory.Options().apply { inSampleSize = sampleSize }
            val decoded = openStream()?.use { BitmapFactory.decodeStream(it, null, decodeOpts) }
                ?: return@runCatching null

            val ratio = minOf(
                maxDimensionPx.toFloat() / decoded.width.coerceAtLeast(1),
                maxDimensionPx.toFloat() / decoded.height.coerceAtLeast(1),
                1f,
            )
            val scaled = if (ratio < 1f) {
                val tw = (decoded.width * ratio).toInt().coerceAtLeast(1)
                val th = (decoded.height * ratio).toInt().coerceAtLeast(1)
                Bitmap.createScaledBitmap(decoded, tw, th, true).also {
                    if (it !== decoded) decoded.recycle()
                }
            } else {
                decoded
            }

            val out = ByteArrayOutputStream()
            scaled.compress(Bitmap.CompressFormat.JPEG, 90, out)
            scaled.recycle()
            out.toByteArray()
        }.getOrNull()
    }
}
