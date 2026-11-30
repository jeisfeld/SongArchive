package de.jeisfeld.songarchive.sync

import android.content.Context
import androidx.core.net.toUri

internal fun hasPrivateSongAccess(context: Context): Boolean = try {
    context.contentResolver.call(
        "content://de.jeisfeld.songarchivexplugin.provider".toUri(), "verify", null, null
    )?.getString("status") == "PLUGIN_VERIFIED_12345"
} catch (_: Exception) {
    false
}
