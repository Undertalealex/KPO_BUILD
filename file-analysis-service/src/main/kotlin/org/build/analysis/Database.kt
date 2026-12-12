package org.build.analysis

import org.h2.jdbcx.JdbcConnectionPool
import java.sql.Connection
import java.sql.ResultSet

// Небольшая JDBC-обёртка над встроенной базой данных H2.
class Database(url: String) {
    private val pool: JdbcConnectionPool = JdbcConnectionPool.create(url, "sa", "")

    fun <T> connection(block: (Connection) -> T): T = pool.connection.use(block)

    fun <T> transaction(block: (Connection) -> T): T = pool.connection.use { c ->
        c.autoCommit = false
        try {
            block(c).also { c.commit() }
        } catch (e: Throwable) {
            c.rollback()
            throw e
        }
    }

    fun close() = pool.dispose()
}

fun <T> ResultSet.mapRows(mapper: (ResultSet) -> T): List<T> {
    val result = mutableListOf<T>()
    while (next()) result += mapper(this)
    return result
}
