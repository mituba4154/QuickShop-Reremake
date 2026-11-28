/*
 * This file is a part of project QuickShop, the name is ShopLoader.kt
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

package org.maxgamer.quickshop.shop

import com.dumptruckman.bukkit.configuration.json.JsonConfiguration
import com.google.gson.JsonSyntaxException
import com.google.gson.annotations.SerializedName
import org.bukkit.Bukkit
import org.bukkit.Location
import org.bukkit.Material
import org.bukkit.World
import org.bukkit.configuration.InvalidConfigurationException
import org.bukkit.configuration.file.YamlConfiguration
import org.bukkit.inventory.ItemStack
import org.maxgamer.quickshop.QuickShop
import org.maxgamer.quickshop.api.shop.Shop
import org.maxgamer.quickshop.api.shop.ShopModerator
import org.maxgamer.quickshop.api.shop.ShopType
import org.maxgamer.quickshop.util.JsonUtil
import org.maxgamer.quickshop.util.PlayerFinder
import org.maxgamer.quickshop.util.Timer
import org.maxgamer.quickshop.util.Util
import org.maxgamer.quickshop.util.logging.container.ShopStackingStatusChangeLog
import java.sql.ResultSet
import java.sql.SQLException
import java.util.UUID
import java.util.concurrent.atomic.AtomicBoolean
import java.util.logging.Level

/**
 * A class allow plugin load shops fast and simply.
 */
class ShopLoader(private val plugin: QuickShop) {
    private var errors = 0

    fun loadShops() {
        loadShops(null)
    }

    /**
     * Load all shops in the specified world
     *
     * @param worldName The world name, null if load all shops
     */
    fun loadShops(worldName: String?) {
        plugin.logger.info("Fetching shops from the database...If plugin stuck there, check your database connection.")
        var loadAfterChunkLoaded = 0
        var loadAfterWorldLoaded = 0
        var loaded = 0
        var total = 0
        var valid = 0
        val pendingLoading = mutableListOf<Shop>()
        try {
            plugin.databaseHelper.selectAllShops().use { warpRS ->
                warpRS.resultSet.use { rs ->
                    val timer = Timer()
                    timer.start()
                    val deleteCorruptShops = plugin.config.getBoolean("debug.delete-corrupt-shops", false)
                    plugin.logger.info("Loading shops from the database...")
                    while (rs.next()) {
                        ++total
                        val origin = ShopRawDatabaseInfo(rs)
                        if (worldName != null && origin.world != worldName) continue
                        val data = try {
                            ShopDatabaseInfo(origin)
                        } catch (exception: Exception) {
                            exceptionHandler(exception, null)
                            continue
                        }
                        if (shopNullCheck(data)) {
                            if (deleteCorruptShops) {
                                plugin.logger.warning("Deleting shop $data caused by corrupted.")
                                plugin.databaseHelper.removeShop(origin.world, origin.x, origin.y, origin.z)
                            } else {
                                Util.debugLog("Trouble database loading debug: $data")
                                Util.debugLog("Somethings gone wrong, skipping the loading...")
                            }
                            continue
                        }
                        // ワールドが未ロード
                        if (data.world == null) {
                            ++loadAfterWorldLoaded
                            continue
                        }
                        val shop: Shop = try {
                            var price = data.price
                            val item = data.item!!
                            if (!plugin.isAllowStack && item.amount > 1) {
                                // スタック設定が変わったので、元データをログに残して 1 個単位へ換算する
                                plugin.logEvent(ShopStackingStatusChangeLog(origin))
                                price /= item.amount
                                item.amount = 1
                            }
                            ContainerShop(
                                plugin, data.location!!, price, item, data.moderators!!, data.isUnlimited,
                                data.type!!, data.extra!!, data.currency, data.isDisableDisplay, data.taxAccount
                            )
                        } catch (exception: Exception) {
                            exceptionHandler(exception, data.location)
                            continue
                        }
                        if (data.needUpdate.get()) shop.setDirty()
                        ++valid
                        val shopLocation = shop.location
                        if (!shopLocation.isWorldLoaded) {
                            ++loadAfterWorldLoaded
                            continue
                        }
                        plugin.shopManager.loadShop(shopLocation.world.name, shop)
                        if (Util.isLoaded(shopLocation)) {
                            pendingLoading += shop
                            ++loaded
                        } else {
                            loadAfterChunkLoaded++
                        }
                    }
                    for (shop in pendingLoading) {
                        val location = shop.location
                        Bukkit.getRegionScheduler().runDelayed(plugin, location, {
                            if (!plugin.isEnabled || shop.isDeleted || shop.isLoaded || !Util.isLoaded(location)) return@runDelayed
                            if (!Util.canBeShop(location.block)) {
                                plugin.shopManager.removeShop(shop)
                                return@runDelayed
                            }
                            try {
                                shop.onLoad()
                                shop.update()
                            } catch (throwable: Throwable) {
                                exceptionHandler(throwable, location)
                            }
                        }, 1)
                    }
                    plugin.logger.info(">> Shop Loader Information")
                    plugin.logger.info("Total           shops: $total")
                    plugin.logger.info("Valid           shops: $valid")
                    plugin.logger.info("Pending              : $loaded")
                    plugin.logger.info("Waiting worlds loaded: $loadAfterWorldLoaded")
                    plugin.logger.info("Waiting chunks loaded: $loadAfterChunkLoaded")
                    plugin.logger.info("Done! Used ${timer.stopAndGetTimePassed()}ms to loaded shops in database.")
                }
            }
        } catch (exception: Exception) {
            exceptionHandler(exception, null)
        }
    }

    private fun shopNullCheck(databaseInfo: ShopDatabaseInfo?): Boolean {
        if (databaseInfo == null) {
            Util.debugLog("Shop object is null")
            return true
        }
        val item = databaseInfo.item
        if (item == null) {
            Util.debugLog("Shop itemStack is null")
            return true
        }
        if (item.type == Material.AIR) {
            Util.debugLog("Shop itemStack type can't be AIR")
            return true
        }
        if (databaseInfo.location == null) {
            Util.debugLog("Shop location is null")
            return true
        }
        val moderators = databaseInfo.moderators
        if (moderators == null || (moderators is SimpleShopModerator && !moderators.hasOwner)) {
            Util.debugLog("Shop owner is null")
            return true
        }
        if (PlayerFinder.findOfflinePlayerByUUID(moderators.owner) == null) {
            Util.debugLog("Shop owner not exist on this server, did you have reset the playerdata?")
        }
        return false
    }

    private fun extraUpgrade(extraString: String): YamlConfiguration {
        if (extraString.isNotEmpty() && !"QuickShop: {}".equals(extraString, ignoreCase = true)) {
            Util.debugLog("Extra API -> Upgrading -> " + extraString.replace("\n", ""))
        }
        val yamlConfiguration = YamlConfiguration()
        val jsonConfiguration = JsonConfiguration()
        try {
            jsonConfiguration.loadFromString(extraString)
        } catch (exception: InvalidConfigurationException) {
            plugin.logger.log(Level.WARNING, "Cannot upgrade extra data: $extraString", exception)
        }
        for (key in jsonConfiguration.getKeys(true)) {
            yamlConfiguration.set(key, jsonConfiguration.get(key))
        }
        return yamlConfiguration
    }

    private fun deserializeExtra(extraString: String, needUpdate: AtomicBoolean): YamlConfiguration {
        if (extraString.startsWith("{")) {
            needUpdate.set(true)
            return extraUpgrade(extraString)
        }
        return try {
            YamlConfiguration().apply { loadFromString(extraString) }
        } catch (exception: InvalidConfigurationException) {
            needUpdate.set(true)
            extraUpgrade(extraString)
        }
    }

    private fun exceptionHandler(ex: Throwable, shopLocation: Location?) {
        errors++
        val logger = plugin.logger
        logger.warning("##########FAILED TO LOAD SHOP##########")
        logger.warning("  >> Error Info:")
        logger.warning(ex.message ?: "null")
        logger.warning("  >> Error Trace")
        ex.printStackTrace()
        logger.warning("  >> Target Location Info")
        logger.warning("Location: " + (shopLocation?.toString() ?: "NULL"))
        logger.warning("Block: " + (shopLocation?.block?.type?.name ?: "NULL"))
        logger.warning("#######################################")
        if (errors > 10) {
            logger.severe("QuickShop detected too many errors when loading shops, you should backup your shop database and ask the developer for help")
        }
    }

    @Synchronized
    fun recoverFromFile(fileContent: String) {
        val gson = JsonUtil.getGson()
        val entries = mutableListOf<ShopRawDatabaseInfo>()
        for (line in fileContent.split("\n")) {
            try {
                val entry: ShopRawDatabaseInfo? = gson.fromJson(line.trim(), ShopRawDatabaseInfo::class.java)
                if (entry?.world != null) entries += entry
            } catch (exception: JsonSyntaxException) {
                plugin.logger.warning("Skipped an invalid shop entry in the recovery file.")
            }
        }
        plugin.logger.info("Scheduling recovery for ${entries.size} shops.")
        Bukkit.getGlobalRegionScheduler().run(plugin) {
            for (entry in entries) {
                val world = plugin.server.getWorld(entry.world!!)
                if (world == null) {
                    plugin.logger.warning("Skipped shop recovery in unloaded world ${entry.world}")
                    continue
                }
                val location = Location(world, entry.x.toDouble(), entry.y.toDouble(), entry.z.toDouble())
                Bukkit.getRegionScheduler().execute(plugin, location) { recoverShop(entry) }
            }
        }
    }

    private fun recoverShop(entry: ShopRawDatabaseInfo) {
        val data = ShopDatabaseInfo(entry)
        if (shopNullCheck(data)) return
        try {
            val shop: Shop = ContainerShop(
                plugin, data.location!!, data.price, data.item!!, data.moderators!!, data.isUnlimited,
                data.type!!, data.extra!!, data.currency, data.isDisableDisplay, data.taxAccount
            )
            plugin.databaseHelper.createShop(shop, null, null)
            plugin.shopManager.loadShop(data.world!!.name, shop)
            shop.update()
            if (Util.isLoaded(shop.location) && !shop.isLoaded) shop.onLoad()
        } catch (failure: Exception) {
            exceptionHandler(failure, data.location)
        }
    }

    val originShopsInDatabase: List<ShopRawDatabaseInfo>
        get() = try {
            readOriginShopsInDatabase()
        } catch (exception: SQLException) {
            exceptionHandler(exception, null)
            emptyList()
        }

    @Throws(SQLException::class)
    fun readOriginShopsInDatabase(): List<ShopRawDatabaseInfo> {
        val shops = mutableListOf<ShopRawDatabaseInfo>()
        plugin.databaseHelper.selectAllShops().use { result ->
            val rows = result.resultSet
            while (rows.next()) shops += ShopRawDatabaseInfo(rows)
        }
        return shops
    }

    /**
     * DB の 1 行。復元ファイルやログに Gson で書き出すため、フィールド名を変えないこと。
     */
    class ShopRawDatabaseInfo internal constructor(rs: ResultSet) {
        var item: String? = rs.getString("itemConfig")
        var moderators: String? = rs.getString("owner")
        var price: Double = rs.getDouble("price")
        var type: Int = rs.getInt("type")

        @SerializedName("unlimited")
        var isUnlimited: Boolean = rs.getBoolean("unlimited")
        var world: String? = rs.getString("world")
        var x: Int = rs.getInt("x")
        var y: Int = rs.getInt("y")
        var z: Int = rs.getInt("z")

        // 古いショップは extra が無い
        var extra: String? = rs.getString("extra") ?: ""
        var currency: String? = rs.getString("currency")

        @SerializedName("disableDisplay")
        var isDisableDisplay: Boolean = rs.getInt("disableDisplay") != 0
        var taxAccount: String? = rs.getString("taxAccount")

        override fun toString(): String = JsonUtil.getGson().toJson(this)
    }

    inner class ShopDatabaseInfo internal constructor(origin: ShopRawDatabaseInfo) {
        var item: ItemStack? = null
        var location: Location? = null
        var moderators: ShopModerator? = null
        var price = 0.0
        var type: ShopType? = null
        var isUnlimited = false
        var world: World? = null
        var x = 0
        var y = 0
        var z = 0
        var extra: YamlConfiguration? = null
        var needUpdate = AtomicBoolean(false)
        var currency: String? = null
        var taxAccount: UUID? = null
        var isDisableDisplay = false

        init {
            try {
                x = origin.x
                y = origin.y
                z = origin.z
                world = origin.world?.let(plugin.server::getWorld)
                location = Location(world, x.toDouble(), y.toDouble(), z.toDouble())
                price = origin.price
                isUnlimited = origin.isUnlimited
                moderators = deserializeModerator(origin.moderators!!, needUpdate)
                type = ShopType.fromID(origin.type)
                item = deserializeItem(origin.item!!)
                extra = deserializeExtra(origin.extra ?: "", needUpdate)
                currency = origin.currency
                isDisableDisplay = origin.isDisableDisplay
                taxAccount = origin.taxAccount?.let(UUID::fromString)
            } catch (exception: Exception) {
                exceptionHandler(exception, location)
            }
        }

        private fun deserializeItem(itemConfig: String): ItemStack? = try {
            Util.deserialize(itemConfig)
        } catch (exception: InvalidConfigurationException) {
            plugin.logger.log(Level.WARNING, "Failed load shop data, because target config can't deserialize the ItemStack", exception)
            Util.debugLog("Failed to load data to the ItemStack: $itemConfig")
            throw RuntimeException("Failed load shop data, because target config can't deserialize the ItemStack", exception)
        }

        private fun deserializeModerator(moderatorJson: String, needUpdate: AtomicBoolean): ShopModerator {
            if (Util.isUUID(moderatorJson)) {
                Util.debugLog("Updating old shop data... for $moderatorJson")
                needUpdate.set(true)
                return SimpleShopModerator(UUID.fromString(moderatorJson))
            }
            return try {
                SimpleShopModerator.deserialize(moderatorJson)
            } catch (exception: JsonSyntaxException) {
                Util.debugLog("Updating old shop data... for $moderatorJson")
                needUpdate.set(true)
                SimpleShopModerator(checkNotNull(PlayerFinder.findUUIDByName(moderatorJson, true, true)) {
                    "Could not resolve the legacy shop owner $moderatorJson"
                })
            }
        }

        override fun toString(): String =
            "ShopLoader.ShopDatabaseInfo(item=$item, location=$location, moderators=$moderators, price=$price, " +
                "type=$type, unlimited=$isUnlimited, world=$world, x=$x, y=$y, z=$z, extra=$extra, " +
                "needUpdate=$needUpdate, currency=$currency, taxAccount=$taxAccount, disableDisplay=$isDisableDisplay)"
    }
}
