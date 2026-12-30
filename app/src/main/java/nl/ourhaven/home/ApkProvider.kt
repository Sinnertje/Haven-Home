package nl.ourhaven.home

import android.content.ContentProvider
import android.content.ContentValues
import android.database.Cursor
import android.database.MatrixCursor
import android.net.Uri
import android.os.ParcelFileDescriptor
import android.provider.OpenableColumns
import java.io.File
import java.io.FileNotFoundException

/** Geeft het gedownloade APK-bestand aan de installer, en een opname aan de app waarmee je deelt. */
class ApkProvider : ContentProvider() {

    // Alleen deze twee soorten bestanden zijn op te vragen.
    private fun file(uri: Uri): File {
        val name = uri.lastPathSegment.orEmpty()
        val apk = Updater.apkFile(context!!)
        if (uri.pathSegments.size == 1 && name == apk.name) return apk
        if (uri.pathSegments.size == 2 && uri.pathSegments[0] == "share" && !name.contains('/') && name.endsWith(".mp4")) {
            return File(File(context!!.cacheDir, "share"), name)
        }
        throw FileNotFoundException(uri.toString())
    }

    override fun onCreate() = true

    override fun getType(uri: Uri) =
        if (uri.lastPathSegment.orEmpty().endsWith(".mp4")) "video/mp4" else "application/vnd.android.package-archive"

    override fun openFile(uri: Uri, mode: String): ParcelFileDescriptor =
        ParcelFileDescriptor.open(file(uri), ParcelFileDescriptor.MODE_READ_ONLY)

    override fun query(
        uri: Uri, projection: Array<out String>?, selection: String?,
        selectionArgs: Array<out String>?, sortOrder: String?
    ): Cursor {
        val columns = arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE)
        val found = file(uri)
        return MatrixCursor(columns).apply { addRow(arrayOf<Any>(found.name, found.length())) }
    }

    override fun insert(uri: Uri, values: ContentValues?): Uri? = null

    override fun delete(uri: Uri, selection: String?, selectionArgs: Array<out String>?) = 0

    override fun update(uri: Uri, values: ContentValues?, selection: String?, selectionArgs: Array<out String>?) = 0
}
