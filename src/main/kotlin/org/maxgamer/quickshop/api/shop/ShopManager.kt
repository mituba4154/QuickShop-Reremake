/*
 * This file is a part of project QuickShop, the name is ShopManager.kt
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

package org.maxgamer.quickshop.api.shop

import org.bukkit.Chunk
import org.bukkit.Location
import org.bukkit.World
import org.bukkit.block.Block
import org.bukkit.block.BlockFace
import org.bukkit.entity.Player
import org.jetbrains.annotations.ApiStatus
import java.util.UUID

/**
 * The manager that managing shops
 */
interface ShopManager {
    /**
     * Checks other plugins to make sure they can use the chest they're making a shop.
     *
     * @param p  The player to check
     * @param b  The block to check
     * @param bf The blockface to check
     * @return True if they're allowed to place a shop there.
     */
    fun canBuildShop(p: Player, b: Block, bf: BlockFace): Boolean

    /**
     * Returns a map of World - Chunk - Shop
     *
     * @return a map of World - Chunk - Shop
     */
    val shops: MutableMap<String, MutableMap<ShopChunk, MutableMap<Location, Shop>>>

    /**
     * Returns a new shop iterator object, allowing iteration over shops easily, instead of sorting
     * through a 3D map.
     *
     * @return a new shop iterator object.
     */
    val shopIterator: Iterator<Shop>

    /**
     * Removes all shops from memory and the world. Does not delete them from the database. Call
     * this on plugin disable ONLY.
     */
    fun clear()

    /**
     * Returns a map of Shops
     *
     * @param c The chunk to search. Referencing doesn't matter, only coordinates and world are
     * used.
     * @return Shops
     */
    fun getShops(c: Chunk): MutableMap<Location, Shop>?

    fun getShops(world: String, chunkX: Int, chunkZ: Int): MutableMap<Location, Shop>?

    /**
     * Returns a map of Chunk - Shop
     *
     * @param world The name of the world (case sensitive) to get the list of shops from
     * @return a map of Chunk - Shop
     */
    fun getShops(world: String): MutableMap<ShopChunk, MutableMap<Location, Shop>>?

    /**
     * Create a shop use Shop and Info object.
     *
     * @param shop The shop object
     * @param info The info object
     */
    fun createShop(shop: Shop, info: Info)

    /**
     * Format the price use formatter
     *
     * @param d        price
     * @param currency currency
     * @param world    shop world
     * @return formated price
     */
    fun format(d: Double, world: World, currency: String?): String?

    /**
     * Format the price use formatter
     *
     * @param d    price
     * @param shop The shop
     * @return formated price
     */
    fun format(d: Double, shop: Shop): String?

    /**
     * Gets a shop in a specific location
     * ATTENTION: This not include attached shops (double-chest)
     *
     * @param loc The location to get the shop from
     * @return The shop at that location
     */
    fun getShop(loc: Location): Shop?

    /**
     * Gets a shop in a specific location
     * ATTENTION: This not include attached shops (double-chest)
     *
     * @param loc                  The location to get the shop from
     * @param skipShopableChecking whether to check is shopable
     * @return The shop at that location
     */
    fun getShop(loc: Location, skipShopableChecking: Boolean): Shop?

    /**
     * Gets a shop in a specific location Include the attached shop, e.g DoubleChest shop.
     *
     * @param loc The location to get the shop from
     * @return The shop at that location
     */
    fun getShopIncludeAttached(loc: Location?): Shop?

    /**
     * Gets a shop in a specific location Include the attached shop, e.g DoubleChest shop.
     *
     * @param loc      The location to get the shop from
     * @param useCache whether to use cache
     * @return The shop at that location
     */
    fun getShopIncludeAttached(loc: Location?, useCache: Boolean): Shop?

    fun bakeShopRuntimeRandomUniqueIdCache(shop: Shop)

    fun getShopFromRuntimeRandomUniqueId(runtimeRandomUniqueId: UUID): Shop?

    fun getShopFromRuntimeRandomUniqueId(runtimeRandomUniqueId: UUID, includeInvalid: Boolean): Shop?

    fun handleChat(p: Player, msg: String)

    /**
     * Load shop method for loading shop into mapping, so getShops method will can find it. It also
     * effects a lots of feature, make sure load it after create it.
     *
     * @param world The world the shop is in
     * @param shop  The shop to load
     */
    fun loadShop(world: String, shop: Shop)

    /**
     * Adds a shop to the world. Does NOT require the chunk or world to be loaded Call shop.onLoad
     * by yourself
     *
     * @param world The name of the world
     * @param shop  The shop to add
     */
    fun addShop(world: String, shop: Shop)

    /**
     * Removes a shop from the world. Does NOT remove it from the database. * REQUIRES * the world
     * to be loaded Call shop.onUnload by your self.
     *
     * @param shop The shop to remove
     */
    fun removeShop(shop: Shop)

    /**
     * @return Returns the Map. Info contains what their last question etc was.
     */
    val actions: MutableMap<UUID, Info>

    /**
     * Get all loaded shops.
     *
     * @return All loaded shops.
     */
    val loadedShops: MutableSet<Shop>

    /**
     * Get a players all shops.
     *
     * Make sure you have caching this, because this need a while to get player's all shops
     *
     * @param playerUUID The player's uuid.
     * @return The list have this player's all shops.
     */
    fun getPlayerAllShops(playerUUID: UUID): MutableList<Shop>

    /**
     * Returns all shops in the whole database, include unloaded.
     *
     * Make sure you have caching this, because this need a while to get all shops
     *
     * @return All shop in the database
     */
    val allShops: MutableList<Shop>

    /**
     * Get the all shops in the world.
     *
     * @param world The world you want get the shops.
     * @return The list have this world all shops
     */
    fun getShopsInWorld(world: World): MutableList<Shop>

    @Deprecated("Use getTax(Shop, UUID)")
    fun getTax(shop: Shop, p: Player): Double

    fun getTax(shop: Shop, p: UUID): Double

    fun shopIsNotValid(uuid: UUID, info: Info, shop: Shop): Boolean

    /**
     * Change the owner to unlimited shop owner.
     * It defined in configuration.
     */
    fun migrateOwnerToUnlimitedShopOwner(shop: Shop)

    /**
     * Getting the Shop Price Limiter
     *
     * @return The shop price limiter
     */
    val priceLimiter: PriceLimiter

    /**
     * Send a purchaseSuccess message for a player.
     *
     * @param purchaser Target player
     * @param shop      Target shop
     * @param amount    Trading item amounts.
     * @param total     the total money payed
     */
    @ApiStatus.Experimental
    fun sendPurchaseSuccess(purchaser: UUID, shop: Shop, amount: Int, total: Double)

    /**
     * Send a sellSuccess message for a player.
     *
     * @param seller Target player
     * @param shop   Target shop
     * @param amount Trading item amounts.
     * @param total  the total money payed
     */
    @ApiStatus.Experimental
    fun sendSellSuccess(seller: UUID, shop: Shop, amount: Int, total: Double)

    /**
     * Send a shop infomation to a player.
     *
     * @param p    Target player
     * @param shop The shop
     */
    @ApiStatus.Experimental
    fun sendShopInfo(p: Player, shop: Shop)
}
