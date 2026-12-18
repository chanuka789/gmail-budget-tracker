package com.chanuka.tally.data.pdf

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.pdf.PdfRenderer
import android.os.ParcelFileDescriptor
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException

/**
 * Turns a PDF into JPEG pictures of its first pages, so DeepSeek can read a receipt that only
 * comes as a PDF. Works on the phone with Android's own PDF reader; the file is deleted after.
 */
object PdfPages {
    suspend fun render(context: Context, pdf: ByteArray, maxPages: Int = 3, width: Int = 1240): List<ByteArray> = withContext(Dispatchers.IO) {
        if (pdf.size < 5 || String(pdf, 0, 5) != "%PDF-") throw IOException("That file isn't a PDF")
        val file = File.createTempFile("receipt", ".pdf", context.cacheDir)
        try {
            file.writeBytes(pdf)
            ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY).use { fd ->
                PdfRenderer(fd).use { r ->
                    (0 until minOf(r.pageCount, maxPages)).map { i ->
                        r.openPage(i).use { page ->
                            val h = (width.toFloat() * page.height / page.width.coerceAtLeast(1)).toInt().coerceIn(1, 4000)
                            val bmp = Bitmap.createBitmap(width, h, Bitmap.Config.ARGB_8888)
                            bmp.eraseColor(Color.WHITE)
                            page.render(bmp, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                            jpeg(bmp).also { bmp.recycle() }
                        }
                    }
                }
            }
        } finally {
            file.delete()
        }
    }

    /** A picture as a JPEG small enough to send: at most 1600 px on its long side. */
    fun jpeg(bmp: Bitmap, maxSide: Int = 1600): ByteArray {
        val scale = minOf(1f, maxSide.toFloat() / maxOf(bmp.width, bmp.height))
        val small = if (scale < 1f) Bitmap.createScaledBitmap(bmp, (bmp.width * scale).toInt().coerceAtLeast(1), (bmp.height * scale).toInt().coerceAtLeast(1), true) else bmp
        return ByteArrayOutputStream().use { out ->
            small.compress(Bitmap.CompressFormat.JPEG, 82, out)
            if (small !== bmp) small.recycle()
            out.toByteArray()
        }
    }
}
