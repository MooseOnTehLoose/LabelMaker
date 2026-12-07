package io.github.mooseontehloose.labelmaker

import android.content.ContentProvider
import android.content.ContentValues
import android.database.Cursor
import android.database.MatrixCursor
import android.net.Uri
import android.os.ParcelFileDescriptor
import android.provider.OpenableColumns
import java.io.File
import java.io.FileNotFoundException

/**
 * Lends the label PDFs in the cache's `labels` folder to the app printing
 * them, one at a time, through the read permission on the intent that sends
 * each one; and lets the camera app write a photo to scan into the `scan`
 * folder, through the write permission on the intent that asks for it.
 * Nothing else is reachable through it.
 */
class LabelFileProvider : ContentProvider() {
    override fun onCreate() = true

    private fun fileFor(uri: Uri): File {
        val name = uri.lastPathSegment ?: throw FileNotFoundException(uri.toString())
        val folder = uri.pathSegments.firstOrNull()
        if (uri.pathSegments.size != 2 || (folder != FOLDER && folder != SCAN_FOLDER) || '/' in name || name.startsWith(".")) {
            throw FileNotFoundException(uri.toString())
        }
        val file = File(File(context!!.cacheDir, folder), name)
        if (!file.isFile) throw FileNotFoundException(uri.toString())
        return file
    }

    override fun openFile(uri: Uri, mode: String): ParcelFileDescriptor {
        val file = fileFor(uri)
        if (mode == "r") return ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY)
        // Only the photo being taken can be written.
        if (uri.pathSegments[0] != SCAN_FOLDER) throw SecurityException("Read only")
        return ParcelFileDescriptor.open(file, ParcelFileDescriptor.parseMode(mode))
    }

    override fun getType(uri: Uri) = if (uri.pathSegments.firstOrNull() == SCAN_FOLDER) "image/jpeg" else "application/pdf"

    override fun query(uri: Uri, projection: Array<out String>?, selection: String?, selectionArgs: Array<out String>?, sortOrder: String?): Cursor {
        val file = fileFor(uri)
        val cols = projection ?: arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE)
        return MatrixCursor(cols, 1).apply {
            addRow(cols.map { if (it == OpenableColumns.SIZE) file.length() else if (it == OpenableColumns.DISPLAY_NAME) file.name else null })
        }
    }

    override fun insert(uri: Uri, values: ContentValues?): Uri? = null
    override fun delete(uri: Uri, selection: String?, selectionArgs: Array<out String>?) = 0
    override fun update(uri: Uri, values: ContentValues?, selection: String?, selectionArgs: Array<out String>?) = 0

    companion object {
        const val FOLDER = "labels"
        const val AUTHORITY = "io.github.mooseontehloose.labelmaker.files"

        const val SCAN_FOLDER = "scan"

        fun folder(context: android.content.Context) = File(context.cacheDir, FOLDER)

        fun uriFor(file: File): Uri = Uri.Builder().scheme("content").authority(AUTHORITY).appendPath(FOLDER).appendPath(file.name).build()

        /** An empty file for the camera app to save a photo in, and its address. */
        fun photoFile(context: android.content.Context): Pair<File, Uri> {
            val dir = File(context.cacheDir, SCAN_FOLDER).apply { mkdirs() }
            val file = File(dir, "photo.jpg")
            file.delete()
            file.createNewFile()
            return file to Uri.Builder().scheme("content").authority(AUTHORITY).appendPath(SCAN_FOLDER).appendPath(file.name).build()
        }
    }
}
