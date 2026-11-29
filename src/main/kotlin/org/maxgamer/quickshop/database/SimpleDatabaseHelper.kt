/*
 * This file is a part of project QuickShop, the name is SimpleDatabaseHelper.kt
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

import org.bukkit.inventory.ItemStack
import org.maxgamer.quickshop.QuickShop
import org.maxgamer.quickshop.api.database.DatabaseHelper
import org.maxgamer.quickshop.api.shop.Shop
import org.maxgamer.quickshop.api.shop.ShopModerator
import org.maxgamer.quickshop.util.JsonUtil
import org.maxgamer.quickshop.util.Util
import org.maxgamer.quickshop.util.reload.ReloadResult
import org.maxgamer.quickshop.util.reload.ReloadStatus
import org.maxgamer.quickshop.util.reload.Reloadable
import java.sql.PreparedStatement
import java.sql.SQLException
import java.util.Locale
import java.util.UUID
import java.util.function.Consumer
import java.util.logging.Level

/**
 * A Util to execute all SQLs.
 */
class SimpleDatabaseHelper @Throws(SQLException::class) constructor(
    private val plugin: QuickShop,
    private val manager: DatabaseManager
) : DatabaseHelper, Reloadable {

    private val isMySQL: Boolean
        get() = manager.database is MySQLCore

    init {
        plugin.reloadManager.register(this)
        init()
    }

    @Throws(SQLException::class)
    private fun init() {
        if (!manager.hasTable(prefixed("shops"))) {
            createShopsTable()
        }
        if (!manager.hasTable(prefixed("messages"))) {
            createMessagesTable()
        }
        if (!manager.hasTable(prefixed("logs"))) {
            createLogsTable()
        }
        if (!manager.hasTable(prefixed("external_cache"))) {
            createExternalCacheTable()
        }
        checkColumns()
    }

    private fun prefixed(name: String): String = manager.database.tablePrefix + name

    /**
     * 接頭辞付きの引用済みテーブル名。接頭辞は [DatabaseManager] の生成時に検証済み。
     */
    private fun table(name: String): String = "`${prefixed(name)}`"

    /**
     * Creates the database table 'shops'.
     */
    private fun createShopsTable() {
        val sqlString = if (isMySQL) {
            "CREATE TABLE ${table("shops")} (owner  VARCHAR(255) NOT NULL, price  double(32, 2) NOT NULL, itemConfig TEXT CHARACTER SET utf8mb4 COLLATE utf8mb4_general_ci, x  INTEGER(32) NOT NULL, y  INTEGER(32) NOT NULL, z  INTEGER(32) NOT NULL, world VARCHAR(128) NOT NULL, unlimited  boolean, type  boolean, PRIMARY KEY (x, y, z, world) );"
        } else {
            "CREATE TABLE ${table("shops")} (owner  VARCHAR(255) NOT NULL, price  double(32, 2) NOT NULL, itemConfig TEXT CHARSET utf8 NOT NULL, x  INTEGER(32) NOT NULL, y  INTEGER(32) NOT NULL, z  INTEGER(32) NOT NULL, world VARCHAR(128) NOT NULL, unlimited  boolean, type  boolean, PRIMARY KEY (x, y, z, world) );"
        }
        manager.runInstantTask(DatabaseTask(sqlString))
    }

    /**
     * Creates the database table 'messages'
     */
    private fun createMessagesTable() {
        val createTable = if (isMySQL) {
            "CREATE TABLE ${table("messages")} (owner  VARCHAR(255) NOT NULL, message  TEXT(25) CHARACTER SET utf8mb4 COLLATE utf8mb4_general_ci NOT NULL , time  BIGINT(32) NOT NULL );"
        } else {
            "CREATE TABLE ${table("messages")} (owner  VARCHAR(255) NOT NULL, message  TEXT(25) NOT NULL, time  BIGINT(32) NOT NULL );"
        }
        manager.runInstantTask(DatabaseTask(createTable))
    }

    private fun createLogsTable() {
        manager.runInstantTask(DatabaseTask("CREATE TABLE ${table("logs")} (time BIGINT(32) NOT NULL);"))
        createColumn("logs", "classname", DataType(DataTypeMapping.TEXT, null, ""))
        createColumn("logs", "data", DataType(DataTypeMapping.LONGTEXT, null, ""))
    }

    private fun createExternalCacheTable() {
        manager.runInstantTask(DatabaseTask("CREATE TABLE ${table("external_cache")}  (x INTEGER(32) NOT NULL, y  INTEGER(32) NOT NULL, z  INTEGER(32) NOT NULL, world VARCHAR(128) NOT NULL, PRIMARY KEY (x, y, z, world));"))
        createColumn("external_cache", "space", DataType(DataTypeMapping.INT, null))
        createColumn("external_cache", "stock", DataType(DataTypeMapping.INT, null))
    }

    /**
     * Verifies that all required columns exist.
     */
    private fun checkColumns() {
        plugin.logger.info("Checking and updating database columns, it may take a while...")
        //Extra column
        createColumn("shops", "extra", DataType(DataTypeMapping.LONGTEXT, null, ""))
        createColumn("shops", "currency", DataType(DataTypeMapping.TEXT))
        createColumn("shops", "disableDisplay", DataType(DataTypeMapping.INT, null, -1))
        createColumn("shops", "taxAccount", DataType(DataTypeMapping.VARCHAR, 255 as Int?))

        // 以下の MODIFY / CONVERT は MySQL 専用の構文。SQLite の列定義は作成時のままで読み書きに支障はない。
        if (isMySQL) {
            migrateMySQLSchema()
        }
        plugin.logger.info("Finished!")
    }

    /**
     * 古いバージョンで作られた MySQL スキーマを現行の定義へ寄せる。
     *
     * 既存データを壊さないため、現在の列定義を information_schema で確認して必要なときだけ変更する。
     * NOT NULL 化する列に NULL 行があれば変更しない（MySQL が NULL を 0 や空文字へ書き換え、
     * 価格 0 のショップなどを生むのを防ぐ）。列を縮める変更は行わない。
     */
    private fun migrateMySQLSchema() {
        // V3.4.2
        columnInfo("shops", "price")?.let { price ->
            if (price.nullable || price.dataType != "double") {
                modifyNotNullColumn("shops", "price", "double(32,2) NOT NULL AFTER `owner`")
            }
        }
        // V3.4.3
        columnInfo("messages", "time")?.let { time ->
            if (time.nullable || time.dataType != "bigint") {
                modifyNotNullColumn("messages", "time", "BIGINT(32) NOT NULL AFTER `message`")
            }
        }
        migrateTextColumnToUtf8mb4("messages", "message", "owner")
        migrateTextColumnToUtf8mb4("shops", "itemConfig", "price")
        convertTableToUtf8mb4("shops")
        convertTableToUtf8mb4("messages")
        //Using varchar 128 for world name
        widenWorldColumn("shops")
        widenWorldColumn("external_cache")
    }

    private fun migrateTextColumnToUtf8mb4(tableName: String, column: String, after: String) {
        val info = columnInfo(tableName, column) ?: return
        val largerText = info.dataType == "mediumtext" || info.dataType == "longtext"
        if (!info.nullable && info.charset == "utf8mb4" && (largerText || info.dataType == "text")) {
            return
        }
        // CONVERT TO で MEDIUMTEXT 等へ拡張された列を TEXT に戻すと切り詰めが起きるため、型は縮めない。
        val type = if (largerText) info.dataType else "text"
        modifyNotNullColumn(tableName, column, "$type CHARACTER SET utf8mb4 NOT NULL AFTER `$after`")
    }

    private fun widenWorldColumn(tableName: String) {
        val maxLength = columnInfo(tableName, "world")?.maxLength ?: return
        if (maxLength >= 128) {
            return
        }
        // world は主キーの一部なので NOT NULL を明示する（主キー列に NULL 行は存在し得ない）。
        runMigration("ALTER TABLE ${table(tableName)} MODIFY COLUMN `world` VARCHAR(128) NOT NULL")
    }

    private fun convertTableToUtf8mb4(tableName: String) {
        val collation = queryString(
            "SELECT TABLE_COLLATION FROM information_schema.TABLES WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = ?",
            prefixed(tableName)
        ) ?: return
        if (collation.lowercase(Locale.ROOT).startsWith("utf8mb4")) {
            return
        }
        // MySQL はテーブルを複製して変換するので、失敗（照合順序の違いによるキー重複など）しても元のデータは残る。
        runMigration("ALTER TABLE ${table(tableName)} CONVERT TO CHARACTER SET utf8mb4 COLLATE utf8mb4_general_ci")
    }

    private fun modifyNotNullColumn(tableName: String, column: String, definition: String) {
        val nulls = queryLong("SELECT COUNT(*) FROM ${table(tableName)} WHERE `$column` IS NULL") ?: return
        if (nulls > 0) {
            plugin.logger.severe(
                "Skipped migrating ${prefixed(tableName)}.$column to NOT NULL because $nulls row(s) contain NULL. " +
                    "Fix those rows manually; QuickShop will not overwrite them."
            )
            return
        }
        runMigration("ALTER TABLE ${table(tableName)} MODIFY COLUMN `$column` $definition")
    }

    private fun runMigration(sql: String) {
        manager.runInstantTask(DatabaseTask(sql, object : DatabaseTask.Task {
            override fun edit(statement: PreparedStatement) = Unit

            override fun onFailed(exception: SQLException) {
                plugin.logger.log(Level.WARNING, "Database schema migration failed: $sql", exception)
            }
        }))
    }

    private fun columnInfo(tableName: String, column: String): ColumnInfo? {
        val sql = "SELECT DATA_TYPE, IS_NULLABLE, CHARACTER_SET_NAME, CHARACTER_MAXIMUM_LENGTH FROM information_schema.COLUMNS" +
            " WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = ? AND COLUMN_NAME = ?"
        return query(sql, "Could not inspect column ${prefixed(tableName)}.$column", prefixed(tableName), column) { rs ->
            if (!rs.next()) {
                return@query null
            }
            val dataType = rs.getString(1)?.lowercase(Locale.ROOT) ?: ""
            val nullable = "YES".equals(rs.getString(2), ignoreCase = true)
            val charset = rs.getString(3)?.lowercase(Locale.ROOT)
            val maxLength = rs.getLong(4).takeUnless { rs.wasNull() }
            ColumnInfo(dataType, nullable, charset, maxLength)
        }
    }

    private fun queryString(sql: String, parameter: String): String? =
        query(sql, "Database schema query failed: $sql", parameter) { rs -> if (rs.next()) rs.getString(1) else null }

    private fun queryLong(sql: String): Long? =
        query(sql, "Database schema query failed: $sql") { rs -> if (rs.next()) rs.getLong(1) else null }

    /**
     * 文字列引数をバインドした問い合わせを実行する。失敗時は警告を出して null を返す。
     */
    private fun <T> query(sql: String, failureMessage: String, vararg parameters: String, read: (java.sql.ResultSet) -> T?): T? {
        val connection = manager.database.getConnection()
        try {
            connection.get().prepareStatement(sql).use { ps ->
                parameters.forEachIndexed { index, value -> ps.setString(index + 1, value) }
                return ps.executeQuery().use(read)
            }
        } catch (e: SQLException) {
            plugin.logger.log(Level.WARNING, failureMessage, e)
            return null
        } finally {
            connection.release()
        }
    }

    private class ColumnInfo(
        val dataType: String,
        val nullable: Boolean,
        val charset: String?,
        val maxLength: Long?
    )

    override fun createColumn(tableName: String, columnName: String, type: DataType): Boolean {
        try {
            val table = prefixed(tableName)
            val quotedTable = DatabaseManager.quoteIdentifier(table)
            val quotedColumn = DatabaseManager.quoteIdentifier(columnName)
            if (manager.hasColumn(table, columnName)) {
                return false
            }
            var sqlString = if (isMySQL) {
                "alter table $quotedTable add $quotedColumn ${type.datatype.mysql}"
            } else {
                "alter table $quotedTable add column $quotedColumn ${type.datatype.sqlite}"
            }
            type.length?.let { sqlString += "($it) " }
            Util.debugLog("Append sql for creating column is $sqlString")
            manager.runInstantTask(DatabaseTask(sqlString, object : DatabaseTask.Task {
                override fun edit(statement: PreparedStatement) = Unit

                override fun onFailed(exception: SQLException) {
                    QuickShop.getInstance().logger.log(Level.WARNING, "Cannot create column $columnName", exception)
                    Util.debugLog("Cannot create column $columnName, caused by:${exception.message}")
                }
            }))
            return true
        } catch (sqlException: SQLException) {
            QuickShop.getInstance().logger.log(Level.WARNING, "Cannot create column $columnName", sqlException)
            Util.debugLog("Cannot create column $columnName casued by:${sqlException.message}")
            return false
        }
    }

    override fun cleanMessage(weekAgo: Long) {
        manager.addDelayTask(DatabaseTask("DELETE FROM ${table("messages")} WHERE time < ?") { ps -> ps.setLong(1, weekAgo) })
    }

    override fun cleanMessageForPlayer(player: UUID) {
        manager.addDelayTask(DatabaseTask("DELETE FROM ${table("messages")} WHERE owner = ?") { ps -> ps.setString(1, player.toString()) })
    }

    override fun createShop(shop: Shop, onSuccess: Runnable?, onFailed: Consumer<SQLException>?) {
        val update = if (isMySQL) {
            " ON DUPLICATE KEY UPDATE owner = VALUES(owner), price = VALUES(price), itemConfig = VALUES(itemConfig)," +
                " unlimited = VALUES(unlimited), type = VALUES(type), extra = VALUES(extra)"
        } else {
            " ON CONFLICT (x, y, z, world) DO UPDATE SET owner = excluded.owner, price = excluded.price," +
                " itemConfig = excluded.itemConfig, unlimited = excluded.unlimited, type = excluded.type, extra = excluded.extra"
        }
        val sqlString = "INSERT INTO ${table("shops")} (owner, price, itemConfig, x, y, z, world, unlimited, type, extra)" +
            " VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?)" + update
        // DB キューへ入れる前に保存内容を取得する。SQL スレッドでは Shop の参照を読み直さない。
        val location = shop.location.clone()
        val moderator = ShopModerator.serialize(shop.moderator)
        val price = shop.price
        val item = Util.serialize(shop.item)
        val worldName = location.world?.name ?: "undefined"
        val unlimited = shop.isUnlimited
        val shopType = shop.shopType.toID()
        val extra = shop.saveExtraToYaml()
        manager.addDelayTask(DatabaseTask(sqlString, object : DatabaseTask.Task {
            @Throws(SQLException::class)
            override fun edit(statement: PreparedStatement) {
                statement.setString(1, moderator)
                statement.setDouble(2, price)
                statement.setString(3, item)
                statement.setInt(4, location.blockX)
                statement.setInt(5, location.blockY)
                statement.setInt(6, location.blockZ)
                statement.setString(7, worldName)
                statement.setInt(8, if (unlimited) 1 else 0)
                statement.setInt(9, shopType)
                statement.setString(10, extra)
            }

            override fun onSuccess() {
                if (!shop.isDeleted && onSuccess != null) {
                    onSuccess.run()
                }
            }

            override fun onFailed(exception: SQLException) {
                if (onFailed != null) {
                    onFailed.accept(exception)
                } else {
                    plugin.logger.log(Level.WARNING, "Warning: Shop $shop failed save to database, the shop may disappear after plugin reload or server restart!", exception)
                }
            }
        }))
    }

    private fun removeShopSql(): String =
        "DELETE FROM ${table("shops")} WHERE x = ? AND y = ? AND z = ? AND world = ?" + if (isMySQL) " LIMIT 1" else ""

    override fun removeShop(shop: Shop) {
        manager.addDelayTask(DatabaseTask(removeShopSql()) { ps ->
            val location = shop.location
            ps.setInt(1, location.blockX)
            ps.setInt(2, location.blockY)
            ps.setInt(3, location.blockZ)
            ps.setString(4, location.world.name)
        })
    }

    override fun removeShop(world: String?, x: Int, y: Int, z: Int) {
        manager.addDelayTask(DatabaseTask(removeShopSql()) { ps ->
            ps.setInt(1, x)
            ps.setInt(2, y)
            ps.setInt(3, z)
            ps.setString(4, world)
        })
    }

    @Throws(SQLException::class)
    override fun selectAllMessages(): SimpleWarpedResultSet = selectTable("messages")

    @Throws(SQLException::class)
    override fun selectTable(table: String?): SimpleWarpedResultSet {
        val tableName = DatabaseManager.quoteIdentifier(table?.let { prefixed(it) })
        val databaseConnection = manager.database.getConnection()
        try {
            val statement = databaseConnection.get().createStatement()
            try {
                return SimpleWarpedResultSet(statement, statement.executeQuery("SELECT * FROM $tableName"), databaseConnection)
            } catch (failure: Exception) {
                try {
                    statement.close()
                } catch (closeFailure: SQLException) {
                    failure.addSuppressed(closeFailure)
                }
                throw failure
            }
        } catch (failure: Exception) {
            databaseConnection.release()
            throw failure
        }
    }

    @Throws(SQLException::class)
    override fun selectAllShops(): SimpleWarpedResultSet = selectTable("shops")

    override fun saveOfflineTransactionMessage(player: UUID, message: String, time: Long) {
        manager.addDelayTask(DatabaseTask("INSERT INTO ${table("messages")} (owner, message, time) VALUES (?, ?, ?)") { ps ->
            ps.setString(1, player.toString())
            ps.setString(2, message)
            ps.setLong(3, time)
        })
    }

    override fun updateOwner2UUID(ownerUUID: String, x: Int, y: Int, z: Int, worldName: String) {
        val sqlString = "UPDATE ${table("shops")} SET owner = ? WHERE x = ? AND y = ? AND z = ? AND world = ?" +
            if (isMySQL) " LIMIT 1" else ""
        manager.addDelayTask(DatabaseTask(sqlString) { ps ->
            ps.setString(1, ownerUUID)
            ps.setInt(2, x)
            ps.setInt(3, y)
            ps.setInt(4, z)
            ps.setString(5, worldName)
        })
    }

    override fun updateExternalInventoryProfileCache(shop: Shop, space: Int, stock: Int) {
        if (isMySQL) {
            val sqlString = "INSERT INTO ${table("external_cache")} (x,y,z,world,space,stock) VALUES (?,?,?,?,?,?) ON DUPLICATE KEY UPDATE space = ?, stock = ?"
            manager.addDelayTask(DatabaseTask(sqlString) { ps ->
                val location = shop.location
                ps.setInt(1, location.blockX)
                ps.setInt(2, location.blockY)
                ps.setInt(3, location.blockZ)
                ps.setString(4, location.world.name)
                ps.setInt(5, space)
                ps.setInt(6, stock)
                ps.setInt(7, space)
                ps.setInt(8, stock)
            })
        } else {
            val createString = "INSERT OR IGNORE INTO ${table("external_cache")} (x,y,z,world,space,stock) VALUES (?,?,?,?,?,?)"
            manager.addDelayTask(DatabaseTask(createString) { ps ->
                val location = shop.location
                ps.setInt(1, location.blockX)
                ps.setInt(2, location.blockY)
                ps.setInt(3, location.blockZ)
                ps.setString(4, location.world.name)
                ps.setInt(5, space)
                ps.setInt(6, stock)
            })
            val updateString = "UPDATE ${table("external_cache")} SET space = ?, stock = ? WHERE x = ? AND y = ? AND z = ? AND world =?"
            manager.addDelayTask(DatabaseTask(updateString) { ps ->
                val location = shop.location
                ps.setInt(1, space)
                ps.setInt(2, stock)
                ps.setInt(3, location.blockX)
                ps.setInt(4, location.blockY)
                ps.setInt(5, location.blockZ)
                ps.setString(6, location.world.name)
            })
        }
    }

    override fun updateShop(
        owner: String, item: ItemStack, unlimited: Int, shopType: Int,
        price: Double, x: Int, y: Int, z: Int, world: String, extra: String,
        currency: String?, disableDisplay: Boolean, taxAccount: String?
    ) {
        val sqlString = "UPDATE ${table("shops")} SET owner = ?, itemConfig = ?, unlimited = ?, type = ?, price = ?," +
            " extra = ?, currency = ?, disableDisplay = ?, taxAccount = ?" +
            " WHERE x = ? AND y = ? and z = ? and world = ?"
        manager.addDelayTask(DatabaseTask(sqlString) { ps ->
            ps.setString(1, owner)
            ps.setString(2, Util.serialize(item))
            ps.setInt(3, unlimited)
            ps.setInt(4, shopType)
            ps.setDouble(5, price)
            ps.setString(6, extra)
            ps.setString(7, currency)
            ps.setInt(8, if (disableDisplay) 1 else 0)
            ps.setString(9, taxAccount)
            ps.setInt(10, x)
            ps.setInt(11, y)
            ps.setInt(12, z)
            ps.setString(13, world)
        })
    }

    override fun insertHistoryRecord(rec: Any) {
        manager.addDelayTask(DatabaseTask("INSERT INTO ${table("logs")} (time, classname, data) VALUES (?, ?, ?)") { ps ->
            ps.setLong(1, System.currentTimeMillis())
            ps.setString(2, rec.javaClass.name)
            ps.setString(3, JsonUtil.getGson().toJson(rec))
        })
    }

    /**
     * Callback for reloading
     *
     * @return Reloading success
     */
    @Throws(Exception::class)
    /**
     * 接続先とテーブルは起動時に確定する。再読み込みでは同期の DB 問い合わせ（テーブル・列の確認）を
     * 反映スレッドで行わず、データベース設定の変更はサーバーの再起動で反映する。
     */
    override fun reloadModule(): ReloadResult = ReloadResult(ReloadStatus.REQUIRE_RESTART, "Database settings apply after a restart", null)
}
