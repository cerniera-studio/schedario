package com.cerniera.schedario

import android.app.Activity
import android.content.Context
import android.graphics.Bitmap
import android.graphics.ImageDecoder
import android.graphics.Paint
import android.graphics.RectF
import android.os.Bundle
import android.os.CancellationSignal
import android.os.ParcelFileDescriptor
import android.print.PageRange
import android.print.PrintAttributes
import android.print.PrintDocumentAdapter
import android.print.PrintDocumentInfo
import android.print.PrintManager
import android.print.pdf.PrintedPdfDocument
import java.io.File
import java.io.FileOutputStream

/** One picture on one page, as large as the paper lets it be, through Android's own print screen. */
object Paper {
    fun print(a: Activity, i: Item) { a.getSystemService(PrintManager::class.java).print(i.name, Page(a, i), PrintAttributes.Builder().setColorMode(PrintAttributes.COLOR_MODE_COLOR).build()) }

    private class Page(val c: Context, val i: Item) : PrintDocumentAdapter() {
        private var on: PrintAttributes? = null
        override fun onLayout(was: PrintAttributes?, now: PrintAttributes, stop: CancellationSignal?, done: LayoutResultCallback, more: Bundle?) {
            if (stop?.isCanceled == true) { done.onLayoutCancelled(); return }; on = now
            done.onLayoutFinished(PrintDocumentInfo.Builder(i.name).setContentType(PrintDocumentInfo.CONTENT_TYPE_PHOTO).setPageCount(1).build(), was != now)
        }
        override fun onWrite(pages: Array<out PageRange>?, to: ParcelFileDescriptor, stop: CancellationSignal?, done: WriteResultCallback) = Reader.later {
            val doc = PrintedPdfDocument(c, on!!)
            try {
                val b = ImageDecoder.decodeBitmap(ImageDecoder.createSource(File(i.path))) { d, info, _ -> d.allocator = ImageDecoder.ALLOCATOR_SOFTWARE; val k = 3000f / maxOf(info.size.width, info.size.height); if (k < 1) d.setTargetSize((info.size.width * k).toInt().coerceAtLeast(1), (info.size.height * k).toInt().coerceAtLeast(1)) }
                val p = doc.startPage(0); val r = RectF(p.info.contentRect); val turn = b.width > b.height != r.width() > r.height(); val w = if (turn) b.height else b.width; val h = if (turn) b.width else b.height; val k = minOf(r.width() / w, r.height() / h)
                // A wide picture on a tall page is turned to fill it
                p.canvas.apply { translate(r.centerX(), r.centerY()); if (turn) rotate(90f); drawBitmap(b, null, RectF(-b.width * k / 2, -b.height * k / 2, b.width * k / 2, b.height * k / 2), Paint(Paint.FILTER_BITMAP_FLAG)) }
                doc.finishPage(p); FileOutputStream(to.fileDescriptor).use { doc.writeTo(it) }; done.onWriteFinished(arrayOf(PageRange.ALL_PAGES))
            } catch (e: Exception) { done.onWriteFailed("This picture couldn't be printed") } finally { doc.close() }
        }
    }
}
