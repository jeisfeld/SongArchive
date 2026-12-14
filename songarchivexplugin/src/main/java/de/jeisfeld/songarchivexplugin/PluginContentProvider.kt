package de.jeisfeld.songarchivexplugin

import android.content.ContentProvider
import android.content.ContentValues
import android.database.Cursor
import android.net.Uri
import android.os.Bundle

class PluginContentProvider : ContentProvider() {
    override fun onCreate(): Boolean {
        return true
    }

    override fun query(uri: Uri, projection: Array<out String>?, selection: String?, selectionArgs: Array<out String>?, sortOrder: String?): Cursor? {
        return null
    }

    override fun getType(uri: Uri): String? {
        return null
    }

    override fun insert(uri: Uri, values: ContentValues?): Uri? {
        return null
    }

    override fun delete(uri: Uri, selection: String?, selectionArgs: Array<out String>?): Int {
        return 0
    }

    override fun update(uri: Uri, values: ContentValues?, selection: String?, selectionArgs: Array<out String>?): Int {
        return 0
    }

    override fun call(method: String, arg: String?, extras: Bundle?): Bundle? {
        // Android verifies callingPackage against the calling UID. A custom install-time
        // permission may be missing when the archive was installed before this APK.
        if (callingPackage != MAIN_PACKAGE_NAME) return null
        return when (method) {
            "verify" -> {
                val result = Bundle()
                result.putString("status", "PLUGIN_VERIFIED_12345")
                result
            }
            else -> null
        }
    }

}
