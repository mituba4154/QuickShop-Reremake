/*
 * This file is a part of project QuickShop, the name is SimpleDatabaseHelper.java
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

package org.maxgamer.quickshop.database;

import org.bukkit.Location;
import org.bukkit.inventory.ItemStack;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.maxgamer.quickshop.QuickShop;
import org.maxgamer.quickshop.api.database.DatabaseHelper;
import org.maxgamer.quickshop.api.shop.Shop;
import org.maxgamer.quickshop.api.shop.ShopModerator;
import org.maxgamer.quickshop.util.JsonUtil;
import org.maxgamer.quickshop.util.Util;
import org.maxgamer.quickshop.util.reload.ReloadResult;
import org.maxgamer.quickshop.util.reload.ReloadStatus;
import org.maxgamer.quickshop.util.reload.Reloadable;

import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.Locale;
import java.util.UUID;
import java.util.function.Consumer;
import java.util.logging.Level;

/**
 * A Util to execute all SQLs.
 */
public class SimpleDatabaseHelper implements DatabaseHelper, Reloadable {


    @NotNull
    private final DatabaseManager manager;

    @NotNull
    private final QuickShop plugin;

    public SimpleDatabaseHelper(@NotNull QuickShop plugin, @NotNull DatabaseManager manager) throws SQLException {
        this.plugin = plugin;
        this.manager = manager;
        plugin.getReloadManager().register(this);
        init();
    }

    private void init() throws SQLException {
        if (!manager.hasTable(prefixed("shops"))) {
            createShopsTable();
        }
        if (!manager.hasTable(prefixed("messages"))) {
            createMessagesTable();
        }
        if (!manager.hasTable(prefixed("logs"))) {
            createLogsTable();
        }
        if (!manager.hasTable(prefixed("external_cache"))) {
            createExternalCacheTable();
        }
        checkColumns();
    }

    /**
     * Creates the database table 'shops'.
     */

    private void createShopsTable() {
        String sqlString = "CREATE TABLE " + table("shops") + " (owner  VARCHAR(255) NOT NULL, price  double(32, 2) NOT NULL, itemConfig TEXT CHARSET utf8 NOT NULL, x  INTEGER(32) NOT NULL, y  INTEGER(32) NOT NULL, z  INTEGER(32) NOT NULL, world VARCHAR(128) NOT NULL, unlimited  boolean, type  boolean, PRIMARY KEY (x, y, z, world) );";
        if (manager.getDatabase() instanceof MySQLCore) {
            sqlString = "CREATE TABLE " + table("shops") + " (owner  VARCHAR(255) NOT NULL, price  double(32, 2) NOT NULL, itemConfig TEXT CHARACTER SET utf8mb4 COLLATE utf8mb4_general_ci, x  INTEGER(32) NOT NULL, y  INTEGER(32) NOT NULL, z  INTEGER(32) NOT NULL, world VARCHAR(128) NOT NULL, unlimited  boolean, type  boolean, PRIMARY KEY (x, y, z, world) );";
        }
        manager.runInstantTask(new DatabaseTask(sqlString));
    }

    /**
     * Creates the database table 'messages'
     */
    private void createMessagesTable() {
        String createTable = "CREATE TABLE " + table("messages") + " (owner  VARCHAR(255) NOT NULL, message  TEXT(25) NOT NULL, time  BIGINT(32) NOT NULL );";
        if (manager.getDatabase() instanceof MySQLCore) {
            createTable = "CREATE TABLE " + table("messages") + " (owner  VARCHAR(255) NOT NULL, message  TEXT(25) CHARACTER SET utf8mb4 COLLATE utf8mb4_general_ci NOT NULL , time  BIGINT(32) NOT NULL );";
        }
        manager.runInstantTask(new DatabaseTask(createTable));
    }

    private void createLogsTable() {
        String createTable = "CREATE TABLE " + table("logs") + " (time BIGINT(32) NOT NULL);";
        manager.runInstantTask(new DatabaseTask(createTable));
        createColumn("logs", "classname", new DataType(DataTypeMapping.TEXT, null, ""));
        createColumn("logs", "data", new DataType(DataTypeMapping.LONGTEXT, null, ""));
    }

    private void createExternalCacheTable() {
        String createTable = "CREATE TABLE " + table("external_cache") + "  (x INTEGER(32) NOT NULL, y  INTEGER(32) NOT NULL, z  INTEGER(32) NOT NULL, world VARCHAR(128) NOT NULL, PRIMARY KEY (x, y, z, world));";
        manager.runInstantTask(new DatabaseTask(createTable));
        createColumn("external_cache", "space", new DataType(DataTypeMapping.INT, null));
        createColumn("external_cache", "stock", new DataType(DataTypeMapping.INT, null));
    }


    private String prefixed(String name) {
        return manager.getDatabase().getTablePrefix() + name;
    }

    /**
     * 接頭辞付きの引用済みテーブル名。接頭辞は {@link DatabaseManager} の生成時に検証済み。
     */
    private String table(String name) {
        return "`" + prefixed(name) + "`";
    }

    /**
     * Verifies that all required columns exist.
     */
    private void checkColumns() {
        plugin.getLogger().info("Checking and updating database columns, it may take a while...");
        //Extra column
        createColumn("shops", "extra", new DataType(DataTypeMapping.LONGTEXT, null, ""));
        createColumn("shops", "currency", new DataType(DataTypeMapping.TEXT));
        createColumn("shops", "disableDisplay", new DataType(DataTypeMapping.INT, null, -1));
        createColumn("shops", "taxAccount", new DataType(DataTypeMapping.VARCHAR, 255));

        // 以下の MODIFY / CONVERT は MySQL 専用の構文。SQLite の列定義は作成時のままで読み書きに支障はない。
        if (manager.getDatabase() instanceof MySQLCore) {
            migrateMySQLSchema();
        }
        plugin.getLogger().info("Finished!");
    }

    /**
     * 古いバージョンで作られた MySQL スキーマを現行の定義へ寄せる。
     * <p>
     * 既存データを壊さないため、現在の列定義を information_schema で確認して必要なときだけ変更する。
     * NOT NULL 化する列に NULL 行があれば変更しない（MySQL が NULL を 0 や空文字へ書き換え、
     * 価格 0 のショップなどを生むのを防ぐ）。列を縮める変更は行わない。
     */
    private void migrateMySQLSchema() {
        // V3.4.2
        ColumnInfo price = columnInfo("shops", "price");
        if (price != null && (price.nullable || !"double".equals(price.dataType))) {
            modifyNotNullColumn("shops", "price", "double(32,2) NOT NULL AFTER `owner`");
        }
        // V3.4.3
        ColumnInfo time = columnInfo("messages", "time");
        if (time != null && (time.nullable || !"bigint".equals(time.dataType))) {
            modifyNotNullColumn("messages", "time", "BIGINT(32) NOT NULL AFTER `message`");
        }
        migrateTextColumnToUtf8mb4("messages", "message", "owner");
        migrateTextColumnToUtf8mb4("shops", "itemConfig", "price");
        convertTableToUtf8mb4("shops");
        convertTableToUtf8mb4("messages");
        //Using varchar 128 for world name
        widenWorldColumn("shops");
        widenWorldColumn("external_cache");
    }

    private void migrateTextColumnToUtf8mb4(String tableName, String column, String after) {
        ColumnInfo info = columnInfo(tableName, column);
        if (info == null) {
            return;
        }
        boolean largerText = "mediumtext".equals(info.dataType) || "longtext".equals(info.dataType);
        if (!info.nullable && "utf8mb4".equals(info.charset) && (largerText || "text".equals(info.dataType))) {
            return;
        }
        // CONVERT TO で MEDIUMTEXT 等へ拡張された列を TEXT に戻すと切り詰めが起きるため、型は縮めない。
        String type = largerText ? info.dataType : "text";
        modifyNotNullColumn(tableName, column, type + " CHARACTER SET utf8mb4 NOT NULL AFTER `" + after + "`");
    }

    private void widenWorldColumn(String tableName) {
        ColumnInfo world = columnInfo(tableName, "world");
        if (world == null || world.maxLength == null || world.maxLength >= 128) {
            return;
        }
        // world は主キーの一部なので NOT NULL を明示する（主キー列に NULL 行は存在し得ない）。
        runMigration("ALTER TABLE " + table(tableName) + " MODIFY COLUMN `world` VARCHAR(128) NOT NULL");
    }

    private void convertTableToUtf8mb4(String tableName) {
        String collation = queryString("SELECT TABLE_COLLATION FROM information_schema.TABLES WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = ?", prefixed(tableName));
        if (collation == null || collation.toLowerCase(Locale.ROOT).startsWith("utf8mb4")) {
            return;
        }
        // MySQL はテーブルを複製して変換するので、失敗（照合順序の違いによるキー重複など）しても元のデータは残る。
        runMigration("ALTER TABLE " + table(tableName) + " CONVERT TO CHARACTER SET utf8mb4 COLLATE utf8mb4_general_ci");
    }

    private void modifyNotNullColumn(String tableName, String column, String definition) {
        Long nulls = queryLong("SELECT COUNT(*) FROM " + table(tableName) + " WHERE `" + column + "` IS NULL");
        if (nulls == null) {
            return;
        }
        if (nulls > 0) {
            plugin.getLogger().severe("Skipped migrating " + prefixed(tableName) + "." + column + " to NOT NULL because "
                    + nulls + " row(s) contain NULL. Fix those rows manually; QuickShop will not overwrite them.");
            return;
        }
        runMigration("ALTER TABLE " + table(tableName) + " MODIFY COLUMN `" + column + "` " + definition);
    }

    private void runMigration(String sql) {
        manager.runInstantTask(new DatabaseTask(sql, new DatabaseTask.Task() {
            @Override
            public void edit(PreparedStatement ps) {
            }

            @Override
            public void onFailed(SQLException e) {
                plugin.getLogger().log(Level.WARNING, "Database schema migration failed: " + sql, e);
            }
        }));
    }

    @Nullable
    private ColumnInfo columnInfo(String tableName, String column) {
        String sql = "SELECT DATA_TYPE, IS_NULLABLE, CHARACTER_SET_NAME, CHARACTER_MAXIMUM_LENGTH FROM information_schema.COLUMNS"
                + " WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = ? AND COLUMN_NAME = ?";
        DatabaseConnection connection = manager.getDatabase().getConnection();
        try (PreparedStatement ps = connection.get().prepareStatement(sql)) {
            ps.setString(1, prefixed(tableName));
            ps.setString(2, column);
            try (ResultSet rs = ps.executeQuery()) {
                if (!rs.next()) {
                    return null;
                }
                String dataType = rs.getString(1);
                boolean nullable = "YES".equalsIgnoreCase(rs.getString(2));
                String charset = rs.getString(3);
                long maxLength = rs.getLong(4);
                Long length = rs.wasNull() ? null : maxLength;
                return new ColumnInfo(dataType == null ? "" : dataType.toLowerCase(Locale.ROOT), nullable,
                        charset == null ? null : charset.toLowerCase(Locale.ROOT), length);
            }
        } catch (SQLException e) {
            plugin.getLogger().log(Level.WARNING, "Could not inspect column " + prefixed(tableName) + "." + column, e);
            return null;
        } finally {
            connection.release();
        }
    }

    @Nullable
    private String queryString(String sql, String parameter) {
        DatabaseConnection connection = manager.getDatabase().getConnection();
        try (PreparedStatement ps = connection.get().prepareStatement(sql)) {
            ps.setString(1, parameter);
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next() ? rs.getString(1) : null;
            }
        } catch (SQLException e) {
            plugin.getLogger().log(Level.WARNING, "Database schema query failed: " + sql, e);
            return null;
        } finally {
            connection.release();
        }
    }

    @Nullable
    private Long queryLong(String sql) {
        DatabaseConnection connection = manager.getDatabase().getConnection();
        try (PreparedStatement ps = connection.get().prepareStatement(sql); ResultSet rs = ps.executeQuery()) {
            return rs.next() ? rs.getLong(1) : null;
        } catch (SQLException e) {
            plugin.getLogger().log(Level.WARNING, "Database schema query failed: " + sql, e);
            return null;
        } finally {
            connection.release();
        }
    }

    private static final class ColumnInfo {
        private final String dataType;
        private final boolean nullable;
        @Nullable
        private final String charset;
        @Nullable
        private final Long maxLength;

        private ColumnInfo(String dataType, boolean nullable, @Nullable String charset, @Nullable Long maxLength) {
            this.dataType = dataType;
            this.nullable = nullable;
            this.charset = charset;
            this.maxLength = maxLength;
        }
    }

    @Override
    public boolean createColumn(@NotNull String tableName, @NotNull String columnName, @NotNull DataType type) {

        try {
            String table = prefixed(tableName);
            String quotedTable = DatabaseManager.quoteIdentifier(table);
            String quotedColumn = DatabaseManager.quoteIdentifier(columnName);
            if (manager.hasColumn(table, columnName)) {
                return false;
            }
            String sqlString;
            if (manager.getDatabase() instanceof MySQLCore) {
                sqlString = "alter table " + quotedTable + " add " + quotedColumn + " " + type.getDatatype().getMysql();
            } else {
                sqlString = "alter table " + quotedTable + " add column " + quotedColumn + " " + type.getDatatype().getSqlite();
            }
            if (type.getLength() != null) {
                sqlString += "(" + type.getLength() + ") ";
            }
            Util.debugLog("Append sql for creating column is " + sqlString);
            manager.runInstantTask(new DatabaseTask(sqlString, new DatabaseTask.Task() {
                @Override
                public void edit(PreparedStatement ps) {
                }

                @Override
                public void onFailed(SQLException e) {
                    QuickShop.getInstance().getLogger().log(Level.WARNING, "Cannot create column " + columnName, e);
                    Util.debugLog("Cannot create column " + columnName + ", caused by:" + e.getMessage());
                }
            }));
            return true;
        } catch (SQLException sqlException) {
            QuickShop.getInstance().getLogger().log(Level.WARNING, "Cannot create column " + columnName, sqlException);
            Util.debugLog("Cannot create column " + columnName + " casued by:" + sqlException.getMessage());
            return false;
        }
    }

    @Override
    public void cleanMessage(long weekAgo) {
        String sqlString = "DELETE FROM " + table("messages") + " WHERE time < ?";
        manager.addDelayTask(new DatabaseTask(sqlString, ps -> ps.setLong(1, weekAgo)));
    }

    @Override
    public void cleanMessageForPlayer(@NotNull UUID player) {
        String sqlString = "DELETE FROM " + table("messages") + " WHERE owner = ?";
        manager.addDelayTask(new DatabaseTask(sqlString, (ps) -> ps.setString(1, player.toString())));
    }

    @Override
    public void createShop(@NotNull Shop shop, @Nullable Runnable onSuccess, @Nullable Consumer<SQLException> onFailed) {
        String table = table("shops") + "";
        String update = manager.getDatabase() instanceof MySQLCore
                ? " ON DUPLICATE KEY UPDATE owner = VALUES(owner), price = VALUES(price), itemConfig = VALUES(itemConfig),"
                    + " unlimited = VALUES(unlimited), type = VALUES(type), extra = VALUES(extra)"
                : " ON CONFLICT (x, y, z, world) DO UPDATE SET owner = excluded.owner, price = excluded.price,"
                    + " itemConfig = excluded.itemConfig, unlimited = excluded.unlimited, type = excluded.type, extra = excluded.extra";
        String sqlString = "INSERT INTO " + table + " (owner, price, itemConfig, x, y, z, world, unlimited, type, extra)"
                + " VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?)" + update;
        manager.addDelayTask(new DatabaseTask(sqlString, new DatabaseTask.Task() {
            @Override
            public void edit(PreparedStatement ps) throws SQLException {
                Location location = shop.getLocation();
                //plugin.getDB().execute(q, owner, price, Util.serialize(item), x, y, z, world, unlimited, shopType);
                ps.setString(1, ShopModerator.serialize(shop.getModerator()));
                ps.setDouble(2, shop.getPrice());
                ps.setString(3, Util.serialize(shop.getItem()));
                ps.setInt(4, location.getBlockX());
                ps.setInt(5, location.getBlockY());
                ps.setInt(6, location.getBlockZ());
                String worldName = "undefined";
                if (location.isWorldLoaded()) {
                    worldName = location.getWorld().getName();
                } else {
                    plugin.getLogger().warning("Warning: Shop " + shop + " had null world name due we will save it as undefined world to trying keep data.");
                }
                ps.setString(7, worldName);
                ps.setInt(8, shop.isUnlimited() ? 1 : 0);
                ps.setInt(9, shop.getShopType().toID());
                ps.setString(10, shop.saveExtraToYaml());
            }

            @Override
            public void onSuccess() {
                if (!shop.isDeleted() && onSuccess != null) {
                    onSuccess.run();
                }
            }

            @Override
            public void onFailed(SQLException e) {
                if (onFailed != null) {
                    onFailed.accept(e);
                } else {
                    plugin.getLogger().log(Level.WARNING, "Warning: Shop " + shop + " failed save to database, the shop may disappear after plugin reload or server restart!", e);
                }
            }
        }));
    }

    @Override
    public void removeShop(Shop shop) {
        String sqlString = "DELETE FROM "
                + table("shops") + " WHERE x = ? AND y = ? AND z = ? AND world = ?"
                + (manager.getDatabase() instanceof MySQLCore ? " LIMIT 1" : "");
        manager.addDelayTask(new DatabaseTask(sqlString, (ps) -> {
            Location location = shop.getLocation();
            ps.setInt(1, location.getBlockX());
            ps.setInt(2, location.getBlockY());
            ps.setInt(3, location.getBlockZ());
            ps.setString(4, location.getWorld().getName());
        }));

    }

    @Override
    public void removeShop(String world, int x, int y, int z) {
        String sqlString = "DELETE FROM "
                + table("shops") + " WHERE x = ? AND y = ? AND z = ? AND world = ?"
                + (manager.getDatabase() instanceof MySQLCore ? " LIMIT 1" : "");
        manager.addDelayTask(new DatabaseTask(sqlString, (ps) -> {
            ps.setInt(1, x);
            ps.setInt(2, y);
            ps.setInt(3, z);
            ps.setString(4, world);
        }));

    }

    @Override
    public SimpleWarpedResultSet selectAllMessages() throws SQLException {
        return selectTable("messages");
    }

    @Override
    public SimpleWarpedResultSet selectTable(String table) throws SQLException {
        String tableName = DatabaseManager.quoteIdentifier(prefixed(table));
        DatabaseConnection databaseConnection = manager.getDatabase().getConnection();
        try {
            Statement statement = databaseConnection.get().createStatement();
            try {
                ResultSet result = statement.executeQuery("SELECT * FROM " + tableName);
                return new SimpleWarpedResultSet(statement, result, databaseConnection);
            } catch (SQLException | RuntimeException failure) {
                try {
                    statement.close();
                } catch (SQLException closeFailure) {
                    failure.addSuppressed(closeFailure);
                }
                throw failure;
            }
        } catch (SQLException | RuntimeException failure) {
            databaseConnection.release();
            throw failure;
        }
    }

    @Override
    public SimpleWarpedResultSet selectAllShops() throws SQLException {
        return selectTable("shops");
    }

    @Override
    public void saveOfflineTransactionMessage(@NotNull UUID player, @NotNull String message, long time) {

        String sqlString = "INSERT INTO " + table("messages") + " (owner, message, time) VALUES (?, ?, ?)";
        manager.addDelayTask(
                new DatabaseTask(
                        sqlString,
                        (ps) -> {
                            ps.setString(1, player.toString());
                            ps.setString(2, message);
                            ps.setLong(3, time);
                        }));
    }

    @Override
    public void updateOwner2UUID(@NotNull String ownerUUID, int x, int y, int z, @NotNull String worldName) {
        String sqlString = "UPDATE " + table("shops") + " SET owner = ? WHERE x = ? AND y = ? AND z = ? AND world = ?" + (
                manager.getDatabase() instanceof MySQLCore ? " LIMIT 1" : "");
        manager.addDelayTask(
                new DatabaseTask(sqlString, ps -> {
                    ps.setString(1, ownerUUID);
                    ps.setInt(2, x);
                    ps.setInt(3, y);
                    ps.setInt(4, z);
                    ps.setString(5, worldName);
                }));
    }

    @Override
    public void updateExternalInventoryProfileCache(@NotNull Shop shop, int space, int stock) {

        if (manager.getDatabase() instanceof MySQLCore) {
            String sqlString = "INSERT INTO " + table("external_cache") + " (x,y,z,world,space,stock) VALUES (?,?,?,?,?,?) ON DUPLICATE KEY UPDATE space = ?, stock = ?";
            manager.addDelayTask(
                    new DatabaseTask(sqlString, ps -> {
                        ps.setInt(1, shop.getLocation().getBlockX());
                        ps.setInt(2, shop.getLocation().getBlockY());
                        ps.setInt(3, shop.getLocation().getBlockZ());
                        ps.setString(4, shop.getLocation().getWorld().getName());
                        ps.setInt(5, space);
                        ps.setInt(6, stock);
                        ps.setInt(7, space);
                        ps.setInt(8, stock);
                    }));
        } else {
            String createString = "INSERT OR IGNORE INTO " + table("external_cache") + " (x,y,z,world,space,stock) VALUES (?,?,?,?,?,?)";
            manager.addDelayTask(
                    new DatabaseTask(createString, ps -> {
                        ps.setInt(1, shop.getLocation().getBlockX());
                        ps.setInt(2, shop.getLocation().getBlockY());
                        ps.setInt(3, shop.getLocation().getBlockZ());
                        ps.setString(4, shop.getLocation().getWorld().getName());
                        ps.setInt(5, space);
                        ps.setInt(6, stock);
                    }));
            String updateString = "UPDATE " + table("external_cache") + " SET space = ?, stock = ? WHERE x = ? AND y = ? AND z = ? AND world =?";
            manager.addDelayTask(
                    new DatabaseTask(updateString, ps -> {
                        ps.setInt(1, space);
                        ps.setInt(2, stock);
                        ps.setInt(3, shop.getLocation().getBlockX());
                        ps.setInt(4, shop.getLocation().getBlockY());
                        ps.setInt(5, shop.getLocation().getBlockZ());
                        ps.setString(6, shop.getLocation().getWorld().getName());
                    }));
        }

    }

    @Override
    public void updateShop(@NotNull String owner, @NotNull ItemStack item, int unlimited, int shopType,
                           double price, int x, int y, int z, @NotNull String world, @NotNull String extra,
                           @Nullable String currency, boolean disableDisplay, @Nullable String taxAccount) {
        String sqlString = "UPDATE " + table("shops") + " SET owner = ?, itemConfig = ?, unlimited = ?, type = ?, price = ?," +
                " extra = ?, currency = ?, disableDisplay = ?, taxAccount = ?" +
                " WHERE x = ? AND y = ? and z = ? and world = ?";
        manager.addDelayTask(new DatabaseTask(sqlString, ps -> {
            ps.setString(1, owner);
            ps.setString(2, Util.serialize(item));
            ps.setInt(3, unlimited);
            ps.setInt(4, shopType);
            ps.setDouble(5, price);
            ps.setString(6, extra);
            ps.setString(7, currency);
            ps.setInt(8, disableDisplay ? 1 : 0);
            ps.setString(9, taxAccount);
            ps.setInt(10, x);
            ps.setInt(11, y);
            ps.setInt(12, z);
            ps.setString(13, world);
        }));
        //db.execute(q, owner, Util.serialize(item), unlimited, shopType, price, x, y, z, world);

    }

    @Override
    public void insertHistoryRecord(Object rec) {
        String sqlString = "INSERT INTO " + table("logs") + " (time, classname, data) VALUES (?, ?, ?)";
        manager.addDelayTask(
                new DatabaseTask(
                        sqlString,
                        (ps) -> {
                            ps.setLong(1, System.currentTimeMillis());
                            ps.setString(2, rec.getClass().getName());
                            ps.setString(3, JsonUtil.getGson().toJson(rec));
                        }));
    }

    /**
     * Callback for reloading
     *
     * @return Reloading success
     */
    @Override
    public ReloadResult reloadModule() throws Exception {
        init();
        return ReloadResult.builder().status(ReloadStatus.SUCCESS).build();
    }
}
