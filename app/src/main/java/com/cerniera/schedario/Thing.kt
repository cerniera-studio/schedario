package com.cerniera.schedario

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.RectF

/** A file as itself: its own picture if it has one, else the paper, ledger or waveform it is. */
object Thing {
    fun draw(c: Canvas, i: Item, pic: Bitmap?, at: RectF, src: Rect, p: Paint) {
        if (at.width() <= 0f || at.height() <= 0f) return
        // Off screen, pictures held in graphics memory can't be drawn; a copy can
        val b = pic?.let { if (!c.isHardwareAccelerated && it.config == Bitmap.Config.HARDWARE) it.copy(Bitmap.Config.ARGB_8888, false) else it }
        if (b == null) { c.save(); c.clipRect(at); Art.draw(c, at, i.kind, i.name.hashCode(), p); c.restore(); return }
        val k = maxOf(at.width() / b.width, at.height() / b.height); val sw = at.width() / k; val sh = at.height() / k
        // A page is read from its top; a picture from its middle
        val sx = (b.width - sw) / 2; val sy = if (i.kind == Kind.PDF) 0f else (b.height - sh) / 2
        src.set(sx.toInt(), sy.toInt(), Math.ceil((sx + sw).toDouble()).toInt().coerceAtMost(b.width), Math.ceil((sy + sh).toDouble()).toInt().coerceAtMost(b.height))
        p.reset(); p.isFilterBitmap = true; p.isAntiAlias = true; c.drawBitmap(b, src, at, p)
    }
}
