package org.alraqib

import android.content.Context
import java.net.URI
import javax.net.ssl.HttpsURLConnection
import java.io.FilterInputStream
import java.io.InputStream

internal object ExtraListDownload {
    private const val LIMIT = 16 * 1024 * 1024
    private const val URL = "https://raw.githubusercontent.com/StevenBlack/hosts/master/alternates/gambling-porn/hosts"
    @Volatile var busy = false
    @Volatile var progress = 0
    @Volatile var failed = false

    @Synchronized fun start(context: Context) {
        if (busy) return
        busy = true
        progress = 0
        failed = false
        val app = context.applicationContext
        Thread({
            var connection: HttpsURLConnection? = null
            try {
                connection = URI(URL).toURL().openConnection() as HttpsURLConnection
                connection.instanceFollowRedirects = false
                connection.connectTimeout = 12_000
                connection.readTimeout = 15_000
                connection.setRequestProperty("Accept", "text/plain")
                connection.setRequestProperty("Accept-Encoding", "identity")
                check(connection.responseCode == 200)
                val length = connection.contentLengthLong
                check(length == -1L || length in 1..LIMIT.toLong())
                val deadline = android.os.SystemClock.elapsedRealtime() + 90_000L
                connection.inputStream.use { input ->
                    Hosts.replaceDownload(app, counted(input, length, deadline))
                }
                progress = 100
            } catch (_: Exception) { failed = true }
            finally { connection?.disconnect(); busy = false }
        }, "guardian-extra-list").start()
    }

    private fun counted(input: InputStream, length: Long, deadline: Long) = object : FilterInputStream(input) {
        private var total = 0L
        override fun read(bytes: ByteArray, start: Int, size: Int): Int {
            check(android.os.SystemClock.elapsedRealtime() < deadline)
            val n = super.read(bytes, start, size)
            if (n < 0) {
                check(length < 0 || total == length)
                return n
            }
            total += n
            check(total <= LIMIT)
            progress = if (length > 0) (total * 100 / length).toInt().coerceIn(0, 99) else -1
            return n
        }
    }
}
