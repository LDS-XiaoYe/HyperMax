package com.hypermax.home

import android.app.Activity
import android.content.ClipData
import android.content.ContentProvider
import android.content.ContentValues
import android.content.Intent
import android.content.pm.PackageManager
import android.database.MatrixCursor
import android.net.Uri
import android.os.Bundle
import android.os.ParcelFileDescriptor
import android.provider.OpenableColumns.DISPLAY_NAME
import android.provider.OpenableColumns.SIZE
import android.widget.Toast
import com.hypermax.R
import java.io.File
import java.io.FileNotFoundException

private const val APK = "application/vnd.android.package-archive"

class ShareApkActivity : Activity() {
    override fun onCreate(state: Bundle?) {
        super.onCreate(state)
        val send = Intent(intent).setComponent(null).setPackage(null)
        val pkg = send.getStringExtra(Intent.EXTRA_PACKAGE_NAME)
        if (send.action == Intent.ACTION_SEND && send.type == APK && pkg != null &&
            !send.hasExtra(Intent.EXTRA_STREAM)
        ) {
            val uri = Uri.Builder().scheme("content").authority("$packageName.sharedapk")
                .appendPath("$pkg.apk").build()
            if (packageManager.apkFile(uri)?.canRead() != true) {
                Toast.makeText(this, R.string.load_failed, Toast.LENGTH_SHORT).show()
                finish()
                return
            }
            send.putExtra(Intent.EXTRA_STREAM, uri)
            send.clipData = ClipData.newRawUri(null, uri)
            send.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        startActivity(Intent.createChooser(send, null))
        finish()
    }
}

// Resolve installed packages only. The URI never supplies a filesystem path.
private fun PackageManager.apkFile(uri: Uri): File? {
    val name = uri.pathSegments.singleOrNull() ?: return null
    return try {
        File(getApplicationInfo(name.removeSuffix(".apk"), 0).sourceDir)
    } catch (_: PackageManager.NameNotFoundException) {
        null
    }
}

class ShareApkProvider : ContentProvider() {
    override fun onCreate() = true
    override fun getType(uri: Uri) = APK

    override fun openFile(uri: Uri, mode: String): ParcelFileDescriptor {
        if (mode != "r") throw FileNotFoundException("Read only")
        val apk = requireContext().packageManager.apkFile(uri) ?: throw FileNotFoundException()
        return ParcelFileDescriptor.open(apk, ParcelFileDescriptor.MODE_READ_ONLY)
    }

    override fun query(uri: Uri, projection: Array<out String>?, selection: String?,
                       selectionArgs: Array<out String>?, sortOrder: String?): MatrixCursor? {
        val apk = requireContext().packageManager.apkFile(uri) ?: return null
        val columns = projection ?: arrayOf(DISPLAY_NAME, SIZE)
        return MatrixCursor(columns, 1).apply {
            val row = newRow()
            for (column in columns) row.add(when (column) {
                DISPLAY_NAME -> uri.lastPathSegment
                SIZE -> apk.length()
                else -> null
            })
        }
    }

    override fun insert(uri: Uri, values: ContentValues?) = throw UnsupportedOperationException()
    override fun update(uri: Uri, values: ContentValues?, selection: String?, args: Array<out String>?) =
        throw UnsupportedOperationException()
    override fun delete(uri: Uri, selection: String?, args: Array<out String>?) =
        throw UnsupportedOperationException()
}
