package org.alraqib

import android.content.Context
import androidx.room.Dao
import androidx.room.Database
import androidx.room.Entity
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.Room
import androidx.room.RoomDatabase
import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.net.IDN
import java.util.Locale
import java.util.zip.GZIPInputStream

private val label = Regex("[a-z0-9](?:[a-z0-9-]{0,61}[a-z0-9])?")
private val hostIps = setOf("0.0.0.0", "127.0.0.1", "::", "::1")
private val whitespace = Regex("\\s+")

internal fun domain(value: String): String? {
    if (value.length > 254) return null
    val host = try { IDN.toASCII(value.removeSuffix("."), IDN.USE_STD3_ASCII_RULES).lowercase(Locale.ROOT) }
    catch (_: IllegalArgumentException) { return null }
    val parts = host.split('.')
    if (host.length > 253 || parts.size < 2 || parts.any { !label.matches(it) } ||
        parts.last().all { it.isDigit() } || host == "localhost.localdomain" ||
        host.endsWith(".localhost") || host.endsWith(".local")) return null
    return host
}

internal fun parseHosts(lines: Sequence<String>): Set<String> = buildSet {
    for (raw in lines) {
        val line = raw.substringBefore('#').trim().trimStart('\uFEFF').trim()
        if (line.isEmpty() || line.length > 8192) continue
        val fields = line.split(whitespace)
        val names = when {
            fields[0] in hostIps -> fields.drop(1)
            fields.size == 1 -> fields
            else -> emptyList()
        }
        for (name in names) domain(name)?.let { add(it) }
    }
}

internal fun matchHost(host: String, known: Set<String>): String? {
    var suffix = host
    while (suffix.contains('.')) {
        if (suffix in known) return suffix
        suffix = suffix.substringAfter('.')
    }
    return null
}

@Entity(tableName = "blocked_domains", primaryKeys = ["host", "source"])
internal data class HostEntry(val host: String, val source: Int)
@Entity(tableName = "seed_metadata")
internal data class SeedMetadata(@PrimaryKey val id: Int = 0, val version: Int)

@Dao
internal interface HostDao {
    @Query("SELECT DISTINCT host FROM blocked_domains") fun all(): List<String>
    @Query("SELECT COUNT(*) FROM blocked_domains WHERE source = 3") fun downloadedCount(): Int
    @Query("SELECT version FROM seed_metadata WHERE id = 3") fun downloadedAt(): Int?
    @Query("DELETE FROM blocked_domains WHERE source = :source") fun clear(source: Int)
    @Query("DELETE FROM blocked_domains WHERE host = :host AND source = 2") fun removePersonal(host: String)
    @Insert(onConflict = OnConflictStrategy.IGNORE) fun insert(entries: List<HostEntry>)
    @Insert(onConflict = OnConflictStrategy.REPLACE) fun setSeed(metadata: SeedMetadata)
    @Query("SELECT version FROM seed_metadata WHERE id = 0") fun seedVersion(): Int?
}

@Database(entities = [HostEntry::class, SeedMetadata::class], version = 1)
internal abstract class HostDb : RoomDatabase() { abstract fun hosts(): HostDao }

internal data class KeywordRules(val substrings: Set<String>, val tokens: Set<String>) {
    fun matches(host: String): Boolean {
        for (segment in host.split('.')) {
            if (segment.startsWith("xn--")) continue // Avoid interpreting IDN Punycode as an English word.
            if (substrings.any(segment::contains)) return true
            if (segment.split(TOKEN_BOUNDARY).any(tokens::contains)) return true
        }
        return false
    }

    companion object {
        private val TOKEN_BOUNDARY = Regex("[-0-9]+")
        private val PATTERN = Regex("[a-z][a-z0-9]{2,31}")
        fun parse(lines: Sequence<String>): KeywordRules {
            val parts = lines.map { it.substringBefore('#').trim().split(whitespace) }
                .filter { it.size == 2 && PATTERN.matches(it[1]) }.take(512).toList()
            return KeywordRules(parts.filter { it[0] == "substring" }.map { it[1] }.toSet(),
                parts.filter { it[0] == "token" }.map { it[1] }.toSet())
        }
    }
}

internal object Hosts {
    private const val MAX_BYTES = 16 * 1024 * 1024
    private const val MAX_DOMAINS = 250_000
    private const val SEED_VERSION = 4
    data class DownloadInfo(val count: Int, val epochSeconds: Int)
    @Volatile var downloadInfo: DownloadInfo? = null
        private set
    private const val BUNDLED_LIMIT = 300_000
    @Volatile var keywordsEnabled = true
        private set
    @Volatile private var rules: KeywordRules? = null
    private fun preferences(context: Context) = context.getSharedPreferences("domain_policy", Context.MODE_PRIVATE)

    @Synchronized fun setKeywords(context: Context, enabled: Boolean) {
        preferences(context).edit().putBoolean("keywords", enabled).apply()
        keywordsEnabled = enabled
    }
    val count: Int? get() = snapshot?.size
    @Volatile private var snapshot: Set<String>? = null
    private var db: HostDb? = null

    private fun db(context: Context): HostDb = db ?: Room.databaseBuilder(
        context.applicationContext, HostDb::class.java, "hosts.db"
    ).build().also { db = it }

    private fun load(input: InputStream, limit: Int = MAX_DOMAINS): Set<String> {
        val bytes = ByteArrayOutputStream()
        val buffer = ByteArray(8192)
        input.use {
            while (true) {
                val n = it.read(buffer)
                if (n < 0) break
                require(n <= MAX_BYTES - bytes.size())
                bytes.write(buffer, 0, n)
            }
        }
        return parseHosts(bytes.toString("UTF-8").lineSequence()).also { require(it.size in 1..limit) }
    }

    @Synchronized fun init(context: Context): Set<String> {
        snapshot?.let { return it }
        keywordsEnabled = preferences(context).getBoolean("keywords", true)
        rules = context.assets.open("hostname-keywords.txt").bufferedReader().use { KeywordRules.parse(it.lineSequence()) }
        val database = db(context)
        val dao = database.hosts()
        if (dao.seedVersion() != SEED_VERSION) {
            val seed = context.assets.open("blocklist.hosts.bin").use { raw -> load(GZIPInputStream(raw), BUNDLED_LIMIT) }
            database.runInTransaction {
                dao.clear(0)
                seed.chunked(1_000).forEach { batch -> dao.insert(batch.map { HostEntry(it, 0) }) }
                dao.setSeed(SeedMetadata(version = SEED_VERSION))
            }
        }
        val downloadedAt = dao.downloadedAt()
        if (downloadedAt != null) downloadInfo = DownloadInfo(dao.downloadedCount(), downloadedAt)
        return dao.all().toHashSet().also { snapshot = it }
    }

    @Synchronized fun replace(context: Context, input: InputStream?): Int {
        val data = input?.let(::load) ?: emptySet()
        init(context)
        val database = db(context)
        val dao = database.hosts()
        database.runInTransaction {
            dao.clear(1)
            data.chunked(1_000).forEach { batch -> dao.insert(batch.map { HostEntry(it, 1) }) }
        }
        snapshot = dao.all().toHashSet()
        return data.size
    }

    fun replaceDownload(context: Context, input: InputStream) {
        val data = load(input)
        require(data.size >= 100_000) // Reject error pages, incomplete data and unrelated lists.
        synchronized(this) {
            init(context)
            val database = db(context)
            val dao = database.hosts()
            val now = (System.currentTimeMillis() / 1000L).toInt()
            database.runInTransaction {
                dao.clear(3)
                data.chunked(1_000).forEach { batch -> dao.insert(batch.map { HostEntry(it, 3) }) }
                dao.setSeed(SeedMetadata(id = 3, version = now))
            }
            snapshot = dao.all().toHashSet()
            downloadInfo = DownloadInfo(data.size, now)
        }
    }

    @Synchronized fun changePersonal(context: Context, host: String, add: Boolean) {
        init(context)
        val dao = db(context).hosts()
        if (add) dao.insert(listOf(HostEntry(host, 2))) else dao.removePersonal(host)
        snapshot = dao.all().toHashSet()
    }

    fun match(value: String): String? = domain(value)?.let {
        matchHost(it, snapshot ?: emptySet()) ?: it.takeIf { host -> keywordsEnabled && rules?.matches(host) == true }
    }
}
