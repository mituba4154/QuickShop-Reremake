/*
 * This file is a part of project QuickShop, the name is DatabaseTask.kt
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

import java.sql.Connection
import java.sql.PreparedStatement
import java.sql.SQLException

class DatabaseTask @JvmOverloads constructor(
    private val statement: String,
    private val task: Task = Task {}
) {
    /**
     * 文を実行し、結果に応じて [Task.onSuccess] / [Task.onFailed] を呼ぶ。
     */
    fun run(connection: Connection) {
        val failure = execute(connection)
        if (failure == null) {
            notifySuccess()
        } else {
            notifyFailed(failure)
        }
    }

    /**
     * 文を実行するだけでコールバックは呼ばない。失敗した場合はその例外を返す。
     * キュー処理でコミット結果が確定してから通知するために使う。
     * [Task.edit] 内の実行時例外（ワールド未ロードなど）も失敗として扱い、呼び出し元へ漏らさない。
     */
    internal fun execute(connection: Connection): SQLException? = try {
        connection.prepareStatement(statement).use { prepared ->
            task.edit(prepared)
            prepared.execute()
        }
        null
    } catch (exception: SQLException) {
        exception
    } catch (exception: RuntimeException) {
        SQLException("Database task failed before completing: $statement", exception)
    }

    internal fun notifySuccess() = task.onSuccess()

    internal fun notifyFailed(exception: SQLException) = task.onFailed(exception)

    override fun toString(): String = "DatabaseTask(statement=$statement, task=$task)"

    fun interface Task {
        @Throws(SQLException::class)
        fun edit(statement: PreparedStatement)

        fun onSuccess() = Unit

        fun onFailed(exception: SQLException) {
            exception.printStackTrace()
        }
    }
}
