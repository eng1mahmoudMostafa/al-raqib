package org.alraqib

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.util.AtomicFile
import java.io.File

internal object VideoSetting {
    private const val MAX_BYTES = 256L * 1024L * 1024L
    @Volatile var copying = false
    @Volatile var status = 0
    private fun clip(context: Context) = File(context.filesDir, "reminder-clip.mp4")
    fun file(context: Context) = clip(context).takeIf { it.isFile && it.length() > 0 }

    @Synchronized fun copy(context: Context, uri: Uri, releaseGrant: Boolean) {
        require(uri.scheme == "content")
        val target = AtomicFile(clip(context))
        var output: java.io.FileOutputStream? = null
        try {
            requireNotNull(context.contentResolver.openInputStream(uri)).use { input ->
                val stream = target.startWrite()
                output = stream
                val buffer = ByteArray(64 * 1024)
                var size = 0L
                while (true) {
                    val n = input.read(buffer)
                    if (n == -1) break
                    size += n
                    require(size <= MAX_BYTES)
                    stream.write(buffer, 0, n)
                }
                require(size > 0)
                target.finishWrite(stream)
                output = null
            }
        } finally {
            output?.let(target::failWrite)
            if (releaseGrant) runCatching {
                context.contentResolver.releasePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
        }
    }

    @Synchronized fun clear(context: Context) { AtomicFile(clip(context)).delete(); status = 0 }
}
