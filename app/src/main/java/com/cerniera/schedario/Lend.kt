package com.cerniera.schedario

import android.content.ContentProvider
import android.content.ContentValues
import android.content.Context
import android.database.Cursor
import android.database.MatrixCursor
import android.net.Uri
import android.os.ParcelFileDescriptor
import android.provider.OpenableColumns
import android.webkit.MimeTypeMap
import java.io.File
import java.io.FileNotFoundException
import java.util.UUID

/**
 * Lends one file to another app, to open or share, and only that file: the link holds a word made up
 * on the spot, never a path, and only a file handed out here can be read through it. Read only.
 */
class Lend : ContentProvider() {
    override fun onCreate() = true
    private fun file(u: Uri) = lent[u.pathSegments.firstOrNull()] ?: throw FileNotFoundException("Not lent")
    override fun openFile(u: Uri, mode: String): ParcelFileDescriptor {
        if (mode != "r") throw SecurityException("Read only")
        return ParcelFileDescriptor.open(file(u), ParcelFileDescriptor.MODE_READ_ONLY)
    }
    override fun getType(u: Uri) = runCatching { mime(file(u).name) }.getOrNull()
    override fun query(u: Uri, cols: Array<String>?, s: String?, a: Array<String>?, o: String?): Cursor? {
        val f = runCatching { file(u) }.getOrNull() ?: return null
        val want = cols ?: arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE)
        return MatrixCursor(want).apply { addRow(want.map { when (it) { OpenableColumns.DISPLAY_NAME -> f.name; OpenableColumns.SIZE -> f.length(); else -> null } }) }
    }
    override fun insert(u: Uri, v: ContentValues?) = null
    override fun update(u: Uri, v: ContentValues?, s: String?, a: Array<String>?) = 0
    override fun delete(u: Uri, s: String?, a: Array<String>?) = 0

    companion object {
        private val lent = java.util.concurrent.ConcurrentHashMap<String, File>()
        fun link(c: Context, f: File): Uri {
            val k = lent.entries.firstOrNull { it.value == f }?.key ?: UUID.randomUUID().toString().also { lent[it] = f }
            return Uri.parse("content://${c.packageName}.lend/$k/${Uri.encode(f.name)}")
        }
        fun mime(name: String) = MimeTypeMap.getSingleton().getMimeTypeFromExtension(Kind.ending(name)) ?: "application/octet-stream"
    }
}
