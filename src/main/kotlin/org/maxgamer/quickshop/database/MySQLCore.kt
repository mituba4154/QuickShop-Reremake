/*
 * This file is a part of project QuickShop, the name is MySQLCore.kt
 *  Copyright (C) PotatoCraft Studio and contributors
 *
 *  This program is free software: you can redistribute it and/or modify it
 *  under the terms of the GNU General Public License as published by the
 *  Free Software Foundation, either version 3 of the License, or
 *  (at your option) any later version.
 *
 *  This program is distributed in the hope that it will be useful, but WITHOUT
 *  ANY WARRANTY; without even the implied warranty of MERCHANTABILITY or
 *  FITNESS FOR A PARTICULAR PURPOSE. See the GNU General Public License
 *  for more details.
 *
 *  You should have received a copy of the GNU General Public License
 *  along with this program. If not, see <http://www.gnu.org/licenses/>.
 *
 */

package org.maxgamer.quickshop.database

import org.maxgamer.quickshop.QuickShop
import java.sql.DriverManager
import java.sql.SQLException
import java.util.Properties

class MySQLCore(
    override val plugin: QuickShop,
    host: String,
    user: String,
    pass: String,
    database: String,
    port: String,
    override val tablePrefix: String,
    useSSL: Boolean,
    options: Map<String, String>
) : AbstractDatabaseCore() {
    private val pool = arrayOfNulls<DatabaseConnection>(MAX_CONNECTIONS)

    /**
     * The connection properties... user, pass, autoReconnect..
     */
    private val info = Properties().apply {
        setProperty("autoReconnect", "true")
        setProperty("user", user)
        setProperty("password", pass)
        setProperty("useUnicode", "true")
        setProperty("characterEncoding", "utf8")
        options.forEach { (key, value) -> setProperty(key, value) }
        setProperty("useSSL", useSSL.toString())
    }

    private val url = "jdbc:mysql://$host:$port/$database"

    override val name: String
        get() = "BuiltIn-MySQL"

    override fun closeConnections(deadlineNanos: Long) {
        for (i in pool.indices) {
            val connection = pool[i] ?: continue
            if (awaitRelease(connection, deadlineNanos)) {
                connection.close()
            } else {
                plugin.logger.warning("A MySQL connection was not released before shutdown; closing it anyway.")
                connection.forceClose()
            }
            pool[i] = null
        }
    }

    override fun getConnection0(): DatabaseConnection? {
        for (i in pool.indices) {
            val connection = pool[i] ?: return genConnection(i)
            if (!connection.isUsing) {
                if (connection.isValid) {
                    return connection
                }
                // Else, it is invalid, return another connection.
                connection.close()
                return genConnection(i)
            }
        }
        return null
    }

    private fun genConnection(index: Int): DatabaseConnection {
        try {
            return DatabaseConnection(this, DriverManager.getConnection(url, info)).also { pool[index] = it }
        } catch (e: SQLException) {
            throw RuntimeException("Unable to create a new connection", e)
        }
    }

    private companion object {
        const val MAX_CONNECTIONS = 8
    }
}
