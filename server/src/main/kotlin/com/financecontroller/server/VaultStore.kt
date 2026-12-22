package com.financecontroller.server

import java.io.File
import java.sql.Connection
import java.sql.DriverManager

class LimitExceededException(message: String) : RuntimeException(message)

/**
 * Хранилище изменений на SQLite. Каждое «хранилище» (vault) — это отдельная пара устройств/семья;
 * внутри строка заменяется только строго более новым HLC (last-writer-wins), как и на устройствах.
 * Порядок выдачи задаёт серверный счётчик `seq`: он не зависит от часов устройств.
 */
class VaultStore(file: File, private val limits: Limits = Limits()) : AutoCloseable {

    data class Limits(val maxVaults: Int = 1000, val maxRowsPerVault: Int = 500_000, val pageSize: Int = 5000)

    private val db: Connection = DriverManager.getConnection("jdbc:sqlite:${file.absolutePath}").also { connection ->
        connection.createStatement().use { st ->
            st.execute("PRAGMA journal_mode=WAL")
            st.execute("PRAGMA synchronous=NORMAL")
            st.execute("CREATE TABLE IF NOT EXISTS meta (k TEXT PRIMARY KEY, v INTEGER NOT NULL)")
            st.execute("INSERT OR IGNORE INTO meta (k, v) VALUES ('seq', 0)")
            st.execute(
                """CREATE TABLE IF NOT EXISTS changes (
                    vault TEXT NOT NULL, tbl TEXT NOT NULL, id TEXT NOT NULL,
                    hlc TEXT NOT NULL, deleted INTEGER NOT NULL, payload TEXT NOT NULL, seq INTEGER NOT NULL,
                    PRIMARY KEY (vault, tbl, id))""",
            )
            st.execute("CREATE INDEX IF NOT EXISTS changes_seq ON changes (vault, seq)")
        }
        connection.autoCommit = false
    }

    /** Применяет присланные строки и возвращает чужие изменения новее [since]. Один вызов — одна транзакция. */
    @Synchronized
    fun sync(vault: String, since: Long, incoming: List<Change>): SyncResponse {
        try {
            val seqBefore = currentSeq()
            if (incoming.isNotEmpty()) {
                checkVaultQuota(vault)
                upsert(vault, incoming)
            }
            val seqAfter = currentSeq()
            // Строки, которые только что прислал сам клиент, ему не возвращаем (seq > seqBefore).
            val out = ArrayList<Change>()
            var cursor = since
            var more = false
            db.prepareStatement(
                "SELECT tbl, id, hlc, deleted, payload, seq FROM changes WHERE vault = ? AND seq > ? AND seq <= ? ORDER BY seq LIMIT ?",
            ).use { st ->
                st.setString(1, vault)
                st.setLong(2, since)
                st.setLong(3, seqBefore)
                st.setInt(4, limits.pageSize + 1)
                st.executeQuery().use { rs ->
                    while (rs.next()) {
                        if (out.size == limits.pageSize) { more = true; break }
                        out += Change(rs.getString(1), rs.getString(2), rs.getString(3), rs.getInt(4) == 1, rs.getString(5))
                        cursor = rs.getLong(6)
                    }
                }
            }
            if (!more) cursor = maxOf(seqAfter, since)
            db.commit()
            return SyncResponse(cursor, out, more)
        } catch (failure: Throwable) {
            runCatching { db.rollback() }
            throw failure
        }
    }

    @Synchronized
    fun stats(): Pair<Int, Long> {
        val vaults = db.createStatement().use { st -> st.executeQuery("SELECT COUNT(DISTINCT vault) FROM changes").use { it.next(); it.getInt(1) } }
        val rows = db.createStatement().use { st -> st.executeQuery("SELECT COUNT(*) FROM changes").use { it.next(); it.getLong(1) } }
        return vaults to rows
    }

    private fun currentSeq(): Long =
        db.createStatement().use { st -> st.executeQuery("SELECT v FROM meta WHERE k = 'seq'").use { it.next(); it.getLong(1) } }

    private fun checkVaultQuota(vault: String) {
        val rows = db.prepareStatement("SELECT COUNT(*) FROM changes WHERE vault = ?").use { st ->
            st.setString(1, vault)
            st.executeQuery().use { it.next(); it.getLong(1) }
        }
        if (rows == 0L) {
            val vaults = db.createStatement().use { st -> st.executeQuery("SELECT COUNT(DISTINCT vault) FROM changes").use { it.next(); it.getInt(1) } }
            if (vaults >= limits.maxVaults) throw LimitExceededException("Server is full")
        }
        if (rows >= limits.maxRowsPerVault) throw LimitExceededException("Vault is full")
    }

    private fun upsert(vault: String, incoming: List<Change>) {
        var seq = currentSeq()
        val start = seq
        db.prepareStatement("SELECT hlc FROM changes WHERE vault = ? AND tbl = ? AND id = ?").use { find ->
            db.prepareStatement(
                """INSERT INTO changes (vault, tbl, id, hlc, deleted, payload, seq) VALUES (?, ?, ?, ?, ?, ?, ?)
                   ON CONFLICT (vault, tbl, id) DO UPDATE SET hlc = excluded.hlc, deleted = excluded.deleted,
                   payload = excluded.payload, seq = excluded.seq""",
            ).use { put ->
                for (change in incoming) {
                    find.setString(1, vault); find.setString(2, change.table); find.setString(3, change.id)
                    val existing = find.executeQuery().use { if (it.next()) it.getString(1) else null }
                    if (existing != null && existing >= change.hlc) continue
                    seq++
                    put.setString(1, vault); put.setString(2, change.table); put.setString(3, change.id)
                    put.setString(4, change.hlc); put.setInt(5, if (change.deleted) 1 else 0)
                    put.setString(6, change.payload); put.setLong(7, seq)
                    put.executeUpdate()
                }
            }
        }
        if (seq != start) db.prepareStatement("UPDATE meta SET v = ? WHERE k = 'seq'").use { it.setLong(1, seq); it.executeUpdate() }
    }

    override fun close() = db.close()
}
