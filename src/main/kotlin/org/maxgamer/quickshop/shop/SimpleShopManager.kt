/*
 * This file is a part of project QuickShop, the name is SimpleShopManager.kt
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

import com.google.common.cache.Cache
import com.google.common.cache.CacheBuilder
import com.google.common.collect.MapMaker
import org.bukkit.Bukkit
import org.bukkit.ChatColor
import org.bukkit.Chunk
import org.bukkit.GameMode
import org.bukkit.Location
import org.bukkit.Material
import org.bukkit.World
import org.bukkit.block.Block
import org.bukkit.block.BlockFace
import org.bukkit.block.Container
import org.bukkit.block.data.Waterlogged
import org.bukkit.block.data.type.WallSign
import org.bukkit.configuration.file.YamlConfiguration
import org.bukkit.entity.Player
import org.bukkit.inventory.Inventory
import org.maxgamer.quickshop.QuickShop
import org.maxgamer.quickshop.api.economy.AbstractEconomy
import org.maxgamer.quickshop.api.economy.EconomyTransaction
import org.maxgamer.quickshop.api.event.QSHandleChatEvent
import org.maxgamer.quickshop.api.event.ShopCreateEvent
import org.maxgamer.quickshop.api.event.ShopPreCreateEvent
import org.maxgamer.quickshop.api.event.ShopPurchaseEvent
import org.maxgamer.quickshop.api.event.ShopSuccessPurchaseEvent
import org.maxgamer.quickshop.api.event.ShopTaxEvent
import org.maxgamer.quickshop.api.shop.Info
import org.maxgamer.quickshop.api.shop.PriceLimiter
import org.maxgamer.quickshop.api.shop.PriceLimiterStatus
import org.maxgamer.quickshop.api.shop.Shop
import org.maxgamer.quickshop.api.shop.ShopAction
import org.maxgamer.quickshop.api.shop.ShopChunk
import org.maxgamer.quickshop.api.shop.ShopManager
import org.maxgamer.quickshop.api.shop.ShopType
import org.maxgamer.quickshop.economy.Trader
import org.maxgamer.quickshop.integration.SimpleIntegrationManager
import org.maxgamer.quickshop.localization.LocalizedMessagePair
import org.maxgamer.quickshop.ui.NegiShopInventory
import org.maxgamer.quickshop.util.CalculateUtil
import org.maxgamer.quickshop.util.MsgUtil
import org.maxgamer.quickshop.util.PlayerFinder
import org.maxgamer.quickshop.util.Util
import org.maxgamer.quickshop.util.economyformatter.EconomyFormatter
import org.maxgamer.quickshop.util.reload.ReloadResult
import org.maxgamer.quickshop.util.reload.ReloadStatus
import org.maxgamer.quickshop.util.reload.Reloadable
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit
import java.util.logging.Level
import kotlin.math.floor

/**
 * Manage a lot of shops.
 *
 * 取引（[actionTrade] → [actionBuy]/[actionSell]）はチャット・コマンド・NegiLib インベントリのどの経路からも
 * [handleActionInput] を通り、プレイヤーとショップの両方を所有するスレッド上で同期的に完結させる。
 */
class SimpleShopManager(private val plugin: QuickShop) : ShopManager, Reloadable {
    private val shops: MutableMap<String, MutableMap<ShopChunk, MutableMap<Location, Shop>>> = ConcurrentHashMap()
    private val loadedShops: MutableSet<Shop> = ConcurrentHashMap.newKeySet()
    private val actions: MutableMap<UUID, Info> = ConcurrentHashMap()

    // 取引実行中のショップ（ランタイム ID）。再入による二重取引を防ぐ
    private val tradingShops: MutableSet<UUID> = ConcurrentHashMap.newKeySet()
    private val shopRuntimeUUIDCaching: Cache<UUID, Shop> = CacheBuilder.newBuilder()
        .expireAfterAccess(10, TimeUnit.MINUTES)
        .maximumSize(50)
        .weakValues()
        .initialCapacity(50)
        .build()
    private val formatter = EconomyFormatter(plugin)

    var cacheTaxAccount: Trader? = null
        private set
    var cacheUnlimitedShopAccount: Trader? = null
        private set
    private lateinit var priceLimiter: SimplePriceLimiter
    private var useOldCanBuildAlgorithm = false
    private var autoSign = false

    init {
        Util.ensureThread(false)
        plugin.reloadManager.register(this)
        init()
    }

    private fun init() {
        Util.debugLog("Loading caching tax account...")
        val taxAccount = plugin.config.getString("tax-account", "tax").orEmpty()
        cacheTaxAccount = if (taxAccount.isEmpty()) null else resolveTrader(taxAccount)
        if (plugin.config.getBoolean("unlimited-shop-owner-change")) {
            var account = plugin.config.getString("unlimited-shop-owner-change-account", "").orEmpty()
            if (account.isEmpty()) {
                account = "quickshop"
                plugin.logger.log(Level.WARNING, "unlimited-shop-owner-change-account is empty, default to \"quickshop\"")
            }
            cacheUnlimitedShopAccount = resolveTrader(account)
        }
        priceLimiter = SimplePriceLimiter(plugin)
        useOldCanBuildAlgorithm = plugin.config.getBoolean("limits.old-algorithm")
        autoSign = plugin.config.getBoolean("shop.auto-sign")
    }

    // 名前を解決できないアカウントは null（取引側で既定の扱いになる）
    private fun resolveTrader(account: String): Trader? = if (Util.isUUID(account)) {
        Trader(account, PlayerFinder.findOfflinePlayerByUUID(UUID.fromString(account)))
    } else {
        PlayerFinder.findPlayerProfileByName(account, true, true)?.trader
    }

    override fun reloadModule(): ReloadResult {
        Bukkit.getGlobalRegionScheduler().run(plugin) { init() }
        return ReloadResult.builder().status(ReloadStatus.SCHEDULED).build()
    }

    /**
     * Checks other plugins to make sure they can use the chest they're making a shop.
     *
     * @param p  The player to check
     * @param b  The block to check
     * @param bf The blockface to check
     * @return True if they're allowed to place a shop there.
     */
    override fun canBuildShop(p: Player, b: Block, bf: BlockFace): Boolean {
        Util.ensureThread(false)
        if (plugin.isLimit) {
            val playerShops = getPlayerAllShops(p.uniqueId)
            val owned = if (useOldCanBuildAlgorithm) playerShops.size else playerShops.count { !it.isUnlimited }
            val max = plugin.getShopLimit(p)
            if (owned + 1 > max) {
                plugin.text().of(p, "reached-maximum-can-create", owned.toString(), max.toString()).send()
                return false
            }
        }
        return !Util.fireCancellableEvent(ShopPreCreateEvent(p, b.location))
    }

    /**
     * Returns a map of World - Chunk - Shop
     */
    override fun getShops(): MutableMap<String, MutableMap<ShopChunk, MutableMap<Location, Shop>>> = shops

    /**
     * Returns a new shop iterator object, allowing iteration over shops easily, instead of sorting
     * through a 3D map.
     */
    override fun getShopIterator(): Iterator<Shop> = ShopIterator()

    /**
     * Removes all shops from memory and the world. Does not delete them from the database. Call
     * this on plugin disable ONLY.
     */
    override fun clear() {
        for (shop in loadedShops) {
            val location = shop.location
            // 停止時は所有リージョンのショップだけを安全にアンロードできる
            if (shop.isLoaded && location.isWorldLoaded && Bukkit.isOwnedByCurrentRegion(location)) shop.onUnload()
        }
        loadedShops.clear()
        actions.clear()
        shops.clear()
    }

    /**
     * Returns a map of Shops
     *
     * @param c The chunk to search. Referencing doesn't matter, only coordinates and world are used.
     */
    override fun getShops(c: Chunk): MutableMap<Location, Shop>? = getShops(c.world.name, c.x, c.z)

    override fun getShops(world: String, chunkX: Int, chunkZ: Int): MutableMap<Location, Shop>? =
        getShops(world)?.get(SimpleShopChunk(world, chunkX, chunkZ))

    /**
     * Returns a map of Chunk - Shop
     *
     * @param world The name of the world (case sensitive) to get the list of shops from
     */
    override fun getShops(world: String): MutableMap<ShopChunk, MutableMap<Location, Shop>>? = shops[world]

    private fun processWaterLoggedSign(container: Block, signBlock: Block) {
        val signIsWatered = signBlock.type == Material.WATER
        signBlock.type = Util.getSignMaterial()
        val signBlockState = signBlock.state
        val signBlockData = signBlockState.blockData
        if (signIsWatered && signBlockData is Waterlogged) {
            // 水中に直接置いたように見せる
            signBlockData.isWaterlogged = true
        }
        if (signBlockData is WallSign) {
            val face = container.getFace(signBlock)
            if (face != null) {
                signBlockData.facing = face
                signBlockState.blockData = signBlockData
            }
        } else {
            plugin.logger.warning("Sign material ${signBlockState.type.name} not a WallSign, make sure you using correct sign material.")
        }
        signBlockState.update(true)
    }

    /**
     * Create a shop use Shop and Info object.
     *
     * @param shop The shop object
     * @param info The info object
     */
    override fun createShop(shop: Shop, info: Info) {
        createShop(shop, info, null)
    }

    private fun createShop(shop: Shop, info: Info, fee: EconomyTransaction?): Boolean {
        Util.ensureThread(false)
        val player = plugin.server.getPlayer(shop.owner)
            ?: throw IllegalStateException("The owner creating the shop is offline or not exist")
        val signBlock = info.signBlock
        if (signBlock != null && autoSign) {
            if (signBlock.type.isAir || signBlock.type == Material.WATER) {
                processWaterLoggedSign(shop.location.block, signBlock)
            } else if (!plugin.config.getBoolean("shop.allow-shop-without-space-for-sign")) {
                plugin.text().of(player, "failed-to-put-sign").send()
                Util.debugLog("Sign cannot placed cause no enough space(Not air block)")
                return false
            }
        }
        val location = shop.location.clone()
        val worldName = location.world.name
        addShop(worldName, shop)
        shop.onLoad()
        shop.setSignText()
        plugin.databaseHelper.createShop(shop, null) { failure ->
            plugin.logger.log(Level.WARNING, "Could not save a new shop at $location", failure)
            if (location.isWorldLoaded) {
                // 保存に失敗したショップはそのリージョンで取り消し、作成費を返す
                Bukkit.getRegionScheduler().execute(plugin, location) {
                    val local = getShops(worldName, location.blockX shr 4, location.blockZ shr 4)
                    if (local != null && local[location] === shop && !shop.isDeleted) {
                        shop.delete(true)
                        if (shop.isDeleted) refundFailedCreation(fee, location)
                    }
                }
            }
            player.scheduler.run(plugin, { plugin.text().of(player, "shop-creation-failed").send() }, null)
        }
        return true
    }

    private fun refundFailedCreation(fee: EconomyTransaction?, location: Location) {
        if (fee == null) return
        try {
            if (!fee.compensateCompletedTransaction()) {
                plugin.logger.severe("Could not fully reverse the failed shop creation fee at $location")
            }
        } catch (failure: RuntimeException) {
            plugin.logger.log(Level.SEVERE, "Could not reverse the failed shop creation fee at $location", failure)
        }
    }

    /**
     * Format the price use formatter
     */
    override fun format(d: Double, world: World, currency: String?): String? = formatter.format(d, world, currency)

    /**
     * Format the price use formatter
     */
    override fun format(d: Double, shop: Shop): String? = formatter.format(d, shop)

    /**
     * Gets a shop in a specific location
     *
     * @param loc The location to get the shop from
     * @return The shop at that location
     */
    override fun getShop(loc: Location): Shop? = getShop(loc, false)

    /**
     * Gets a shop in a specific location
     *
     * @param loc                  The location to get the shop from
     * @param skipShopableChecking whether to check is shopable
     * @return The shop at that location
     */
    override fun getShop(loc: Location, skipShopableChecking: Boolean): Shop? {
        if (!skipShopableChecking && !Util.isShoppables(loc.block.type)) return null
        val inChunk = getShops(loc.chunk) ?: return null
        // ダブルチェストの座標ずれを避けるためブロック座標に揃える
        val key = loc.clone().apply {
            x = blockX.toDouble()
            y = blockY.toDouble()
            z = blockZ.toDouble()
        }
        // WorldListener がワールド参照を更新しているので、そのまま比較できる
        return inChunk[key]
    }

    /**
     * Gets a shop in a specific location Include the attached shop, e.g DoubleChest shop.
     */
    override fun getShopIncludeAttached(loc: Location?): Shop? = getShopIncludeAttached(loc, true)

    /**
     * Gets a shop in a specific location Include the attached shop, e.g DoubleChest shop.
     *
     * @param loc      The location to get the shop from
     * @param useCache whether to use cache
     */
    override fun getShopIncludeAttached(loc: Location?, useCache: Boolean): Shop? {
        if (loc == null) {
            Util.debugLog("Location is null.")
            return null
        }
        if (useCache) {
            plugin.shopCache?.let { return it.find(loc, true) }
        }
        return findShopIncludeAttached(loc, false)
    }

    override fun bakeShopRuntimeRandomUniqueIdCache(shop: Shop) {
        shopRuntimeUUIDCaching.put(shop.runtimeRandomUniqueId, shop)
    }

    override fun getShopFromRuntimeRandomUniqueId(runtimeRandomUniqueId: UUID): Shop? =
        getShopFromRuntimeRandomUniqueId(runtimeRandomUniqueId, false)

    override fun getShopFromRuntimeRandomUniqueId(runtimeRandomUniqueId: UUID, includeInvalid: Boolean): Shop? {
        val shop = shopRuntimeUUIDCaching.getIfPresent(runtimeRandomUniqueId)
            ?: return loadedShops.firstOrNull { it.runtimeRandomUniqueId == runtimeRandomUniqueId }
        return if (includeInvalid || shop.isValid) shop else null
    }

    override fun handleChat(p: Player, msg: String) {
        val info = actions[p.uniqueId] ?: return
        handleActionInput(p, info, msg)
    }

    @Deprecated("Use the inventory flow without a chat fallback.")
    fun openCreationInventory(player: Player, info: Info, presetPrice: String?, fallback: Runnable?): Boolean {
        openCreationInventory(player, info, presetPrice)
        return true
    }

    fun openCreationInventory(player: Player, info: Info, presetPrice: String?) {
        val selectType = info.action == ShopAction.CREATE_TYPE_INPUT
        val buying = QuickShop.getPermissionManager().hasPermission(player, "quickshop.create.buy")
        NegiShopInventory.openCreation(plugin, player, info.item, selectType, buying, presetPrice,
            { type, price ->
                // 開いた後に別の操作へ置き換わっていれば無視する
                if (actions[player.uniqueId] !== info) return@openCreation
                if (selectType) {
                    info.pendingCreateMessage = price
                    handleActionInput(player, info, type)
                } else {
                    handleActionInput(player, info, price)
                }
            },
            { actions.remove(player.uniqueId, info) })
    }

    /**
     * チャット・コマンド・インベントリ UI からの入力を処理する唯一の入口。
     *
     * プレイヤーのスレッドで実行し、[Info] は一度だけ消費する（古い UI や連打による二重実行を防ぐ）。
     */
    fun handleActionInput(p: Player, info: Info, input: String) {
        @Suppress("DEPRECATION")
        val message = ChatColor.stripColor(net.md_5.bungee.api.ChatColor.stripColor(input)).orEmpty()
        val event = QSHandleChatEvent(p, message)
        event.callEvent()
        val finalMessage = event.message
        val process = Runnable {
            if (!p.isOnline || !actions.remove(p.uniqueId, info)) return@Runnable
            val location = info.location
            // プレイヤーがショップの近く（同じリージョン）にいる場合だけ、このスレッドで両方を扱える
            if (!location.isWorldLoaded || !Bukkit.isOwnedByCurrentRegion(location) || location.world != p.world ||
                location.distanceSquared(p.location) > 25
            ) {
                plugin.text().of(p, "not-looking-at-shop").send()
                return@Runnable
            }
            when (info.action) {
                ShopAction.CREATE -> actionCreate(p, info, finalMessage)
                ShopAction.CREATE_TYPE_INPUT -> selectCreateType(p, info, finalMessage)
                ShopAction.BUY -> actionTrade(p, info, finalMessage)
                else -> Unit
            }
        }
        if (Bukkit.isOwnedByCurrentRegion(p)) {
            process.run()
        } else {
            p.scheduler.run(plugin, { process.run() }, { actions.remove(p.uniqueId, info) })
        }
    }

    private fun selectCreateType(p: Player, info: Info, message: String) {
        val (type, permission, notice) = when (message.uppercase()) {
            "SELL" -> Triple(ShopType.SELLING, "quickshop.create.sell", "command.now-selling")
            "BUY" -> Triple(ShopType.BUYING, "quickshop.create.buy", "command.now-buying")
            "CANCEL" -> {
                plugin.text().of(p, "shop-creation-cancelled").send()
                return
            }
            else -> {
                plugin.text().of(p, "not-a-valid-shop-type").send()
                return
            }
        }
        val permissions = QuickShop.getPermissionManager()
        if (!permissions.hasPermission(p, permission)) {
            plugin.text().of(p, "no-permission").send()
            return
        }
        info.shopType = type
        plugin.text().of(p, notice, MsgUtil.getTranslateText(info.item)).send()
        info.action = ShopAction.CREATE
        actions[p.uniqueId] = info
        val pending = info.pendingCreateMessage
        if (pending == null) {
            val stackSize = if (plugin.isAllowStack && permissions.hasPermission(p, "quickshop.create.stacks")) info.item.amount else 1
            plugin.text().of(p, "how-much-to-trade-for", MsgUtil.getTranslateText(info.item), stackSize.toString()).send()
        } else {
            handleChat(p, pending)
        }
    }

    /**
     * Load shop method for loading shop into mapping, so getShops method will find it. It also
     * effects a lots of feature, make sure load it after create it.
     *
     * @param world The world the shop is in
     * @param shop  The shop to load
     */
    override fun loadShop(world: String, shop: Shop) {
        addShop(world, shop)
    }

    /**
     * Adds a shop to the world. Does NOT require the chunk or world to be loaded Call shop.onLoad
     * by yourself
     *
     * @param world The name of the world
     * @param shop  The shop to add
     */
    override fun addShop(world: String, shop: Shop) {
        val inWorld = shops.computeIfAbsent(world) { MapMaker().initialCapacity(3).makeMap() }
        // チャンク座標（16 ブロック単位の番号）
        val x = floor(shop.location.blockX / 16.0).toInt()
        val z = floor(shop.location.blockZ / 16.0).toInt()
        val inChunk = inWorld.computeIfAbsent(SimpleShopChunk(world, x, z)) { MapMaker().initialCapacity(1).makeMap() }
        val duplicatedShop = inChunk.put(shop.location, shop)
        if (duplicatedShop != null) {
            if (duplicatedShop.isLoaded) duplicatedShop.onUnload()
            plugin.logger.warning("Found duplicated shop in ${shop.location}, it shouldn't happened!")
        }
    }

    /**
     * Removes a shop from the world. Does NOT remove it from the database. * REQUIRES * the world
     * to be loaded Call shop.onUnload by your self.
     *
     * @param shop The shop to remove
     */
    override fun removeShop(shop: Shop) {
        val loc = shop.location
        getShops(loc.world.name, loc.blockX shr 4, loc.blockZ shr 4)?.remove(loc, shop)
    }

    /**
     * @return Returns the Map. Info contains what their last question etc was.
     */
    override fun getActions(): MutableMap<UUID, Info> = actions

    /**
     * Get all loaded shops.
     */
    override fun getLoadedShops(): MutableSet<Shop> = loadedShops

    /**
     * Get a players all shops.
     *
     * Make sure you have caching this, because this need a while to get player's all shops
     */
    override fun getPlayerAllShops(playerUUID: UUID): MutableList<Shop> =
        getAllShops().filterTo(ArrayList(10)) { it.owner == playerUUID }

    /**
     * Returns all shops in the whole database, include unloaded.
     *
     * Make sure you have caching this, because this need a while to get all shops
     */
    override fun getAllShops(): MutableList<Shop> {
        val all = ArrayList<Shop>()
        for (inWorld in shops.values) {
            for (inChunk in inWorld.values) all.addAll(inChunk.values)
        }
        return all
    }

    /**
     * Get the all shops in the world.
     */
    override fun getShopsInWorld(world: World): MutableList<Shop> = getAllShops().filterTo(ArrayList()) {
        val location = it.location
        location.isWorldLoaded && location.world == world
    }

    /**
     * プレイヤーがショップ（買い取りショップ）へ売る取引。
     */
    fun actionBuy(buyer: UUID, buyerInventory: Inventory, eco: AbstractEconomy, info: Info, shop: Shop, amount: Int) {
        Util.ensureThread(false)
        runExclusiveTrade(buyer, shop) { buyLocked(buyer, buyerInventory, eco, info, shop, amount) }
    }

    private fun buyLocked(buyer: UUID, buyerInventory: Inventory, eco: AbstractEconomy, info: Info, shop: Shop, amount: Int) {
        if (shopIsNotValid(buyer, info, shop)) return
        if (!isValidTradeAmount(amount, shop.item.amount)) {
            plugin.text().of(buyer, if (amount < 1) "negative-amount" else "purchase-failed").send()
            return
        }
        val space = shop.remainingSpace.let { if (it == -1) 10000 else it }
        if (space < amount) {
            plugin.text().of(buyer, "shop-has-no-space", space.toString(), MsgUtil.getTranslateText(shop.item)).send()
            return
        }
        val count = Util.countItems(buyerInventory, shop)
        if (amount > count) {
            plugin.text().of(buyer, "you-dont-have-that-many-items", count.toString(), MsgUtil.getTranslateText(shop.item)).send()
            return
        }

        // 買い取り: ショップ所有者 -> プレイヤー
        val taxModifier = getTax(shop, buyer)
        val total = purchaseTotal(shop, buyer, buyerInventory, amount, taxModifier) ?: return
        val world = shop.location.world
        val builder = EconomyTransaction.builder()
            .core(eco)
            .amount(total)
            .taxModifier(taxModifier)
            .taxAccount(taxAccountFor(shop))
            .currency(shop.currency)
            .world(world)
            .to(buyer)
        val transaction = builder.from(if (paysOwner(shop)) shop.owner else null).build()
        if (!transaction.failSafeCommit()) {
            if (transaction.steps == EconomyTransaction.TransactionSteps.CHECK) {
                plugin.text().of(buyer, "the-owner-cant-afford-to-buy-from-you",
                    format(total, world, shop.currency).orEmpty(),
                    format(eco.getBalance(shop.owner, world, shop.currency), world, shop.currency).orEmpty()).send()
            } else {
                plugin.text().of(buyer, "purchase-failed").send()
                plugin.logger.severe("EconomyTransaction Failed, last error:" + transaction.lastError)
                plugin.logger.severe("Tips: If you see any economy plugin name appears above, please don't ask QuickShop support. Contact with developer of economy plugin. QuickShop didn't process the transaction, we only receive the transaction result from your economy plugin.")
            }
            return
        }

        val player = plugin.server.getPlayer(buyer)
        if (!completeTradeItems(shop, info, buyer, buyerInventory, player, amount, false, transaction)) return

        // 所有者へ通知
        notifyStaff(shop, LocalizedMessagePair.of("player-sold-to-your-store",
            player?.name ?: buyer.toString(), amount.toString(), MsgUtil.getTranslateText(shop.item)))
        if (space == amount) {
            notifyStaff(shop, LocalizedMessagePair.of("shop-out-of-space",
                shop.location.blockX.toString(), shop.location.blockY.toString(), shop.location.blockZ.toString()))
        }
        sendSellSuccess(buyer, shop, amount, total)
        plugin.server.pluginManager.callEvent(ShopSuccessPurchaseEvent(shop, buyer, buyerInventory, amount, total, taxModifier))
        shop.setSignText()
    }

    @Deprecated("Use actionBuy(UUID, Inventory, AbstractEconomy, Info, Shop, int).")
    fun actionBuy(p: Player, eco: AbstractEconomy, info: SimpleInfo, shop: Shop, amount: Int) {
        Util.ensureThread(false)
        actionBuy(p.uniqueId, p.inventory, eco, info, shop, amount)
    }

    @Deprecated("Use getTax(Shop, UUID).")
    override fun getTax(shop: Shop, p: Player): Double = getTax(shop, p.uniqueId)

    override fun getTax(shop: Shop, p: UUID): Double {
        Util.ensureThread(false)
        var tax = plugin.config.getDouble("tax")
        val player = plugin.server.getPlayer(p)
        if (player != null) {
            val permissions = QuickShop.getPermissionManager()
            if (permissions.hasPermission(player, "quickshop.tax")) {
                tax = 0.0
                Util.debugLog("Disable the Tax for player $player cause they have permission quickshop.tax")
            }
            if (shop.isUnlimited && permissions.hasPermission(player, "quickshop.tax.bypassunlimited")) {
                tax = 0.0
                Util.debugLog("Disable the Tax for player $player cause they have permission quickshop.tax.bypassunlimited and shop is unlimited.")
            }
        }
        if (!tax.isFinite() || tax >= 1.0) {
            plugin.logger.warning("Disable tax due to is invalid, it should be in 0.0-1.0 (current value is $tax)")
            tax = 0.0
        }
        // 負の値は税の無効化
        if (tax < 0) tax = 0.0
        // 所有者・スタッフからは税を取らない
        if (shop.moderator.isModerator(p)) tax = 0.0
        val taxEvent = ShopTaxEvent(shop, tax, p)
        taxEvent.callEvent()
        return taxEvent.tax
    }

    fun actionCreate(p: Player, info: Info, message: String) {
        Util.ensureThread(false)
        val permissions = QuickShop.getPermissionManager()
        val permission = if (info.shopType == ShopType.BUYING) "quickshop.create.buy" else "quickshop.create.sell"
        if (!info.isBypassed && !permissions.hasPermission(p, permission)) {
            plugin.text().of(p, "no-permission").send()
            return
        }
        val economy = plugin.economy
        if (economy == null) {
            MsgUtil.sendDirectMessage(p, "Error: Economy system not loaded, type /qs main command to get details.")
            return
        }
        if (plugin.isAllowStack && !p.hasPermission("quickshop.create.stacks")) {
            Util.debugLog("Player $p no permission to create stacks shop, forcing creating single item shop")
            info.item.amount = 1
        }

        val location = info.location
        Util.debugLog("Calling for protection check...")
        // OpenInv 互換のため、バイパス時は保護確認をしない
        if (!info.isBypassed) {
            val result = plugin.permissionChecker.canBuild(p, location)
            if (!result.isSuccess) {
                plugin.text().of(p, "3rd-plugin-build-check-failed", result.message).send()
                if (p.hasPermission("quickshop.alert")) {
                    plugin.text().of(p, "3rd-plugin-build-check-failed-admin", result.message, result.listener).send()
                }
                Util.debugLog("Failed to create shop because protection check failed, found:" + result.message)
                return
            }
        }
        if (getShop(location) != null) {
            plugin.text().of(p, "shop-already-owned").send()
            return
        }
        if (Util.isBlacklistWorld(location.world)) {
            plugin.text().of(p, "disabled-in-this-world").send()
            return
        }
        val block = location.block
        if (Util.isDoubleChest(block.blockData) && !permissions.hasPermission(p, "quickshop.create.double")) {
            plugin.text().of(p, "no-double-chests").send()
            return
        }
        if (!Util.canBeShop(block)) {
            plugin.text().of(p, "chest-was-removed").send()
            return
        }
        // FIXME: Need a better impl
        if (block.type == Material.ENDER_CHEST && !permissions.hasPermission(p, "quickshop.create.enderchest")) return

        if (autoSign) {
            val signType = info.signBlock?.type
            val allowWithoutSign = plugin.config.getBoolean("shop.allow-shop-without-space-for-sign")
            val noSpace = signType == null || (signType != Material.WATER && !signType.isAir)
            if (noSpace && !allowWithoutSign) {
                plugin.text().of(p, "failed-to-put-sign").send()
                return
            }
        }

        // 単価
        val price = try {
            message.toDouble()
        } catch (exception: NumberFormatException) {
            Util.debugLog(exception.message.orEmpty())
            plugin.text().of(p, "not-a-number", message).send()
            return
        }
        val priceCheckResult = priceLimiter.check(info.item, price)
        if (priceCheckResult.status != PriceLimiterStatus.PASS) {
            priceCheckResult.sendErrorMsg(plugin, p, message, MsgUtil.getTranslateText(info.item))
            return
        }
        // スタックショップが無効なら 1 個単位
        if (!plugin.isAllowStack) info.item.amount = 1

        val shop = ContainerShop(
            plugin, location, price, info.item, SimpleShopModerator(p.uniqueId), false, info.shopType,
            YamlConfiguration(), null, false, null
        )
        if (!info.isBypassed) {
            val result = (plugin.integrationHelper as SimpleIntegrationManager).callIntegrationsCanCreate(p, location)
            if (!result.isSuccess) {
                plugin.text().of(p, "integrations-check-failed-create", result.message).send()
                Util.debugLog("Cancelled by integrations: $result")
                return
            }
        }
        if (Util.fireCancellableEvent(ShopCreateEvent(shop, p.uniqueId))) {
            Util.debugLog("Cancelled by plugin")
            return
        }
        // 作成費はイベント後に徴収する（キャンセル時に返金が不要になるように）
        var createCost = plugin.config.getDouble("shop.cost")
        if (permissions.hasPermission(p, "quickshop.bypasscreatefee")) createCost = 0.0
        var economyTransaction: EconomyTransaction? = null
        if (createCost > 0) {
            val toTaxAccount = plugin.config.getBoolean("shop.cost-goto-tax-account")
            val transaction = EconomyTransaction.builder()
                .taxAccount(cacheTaxAccount)
                .taxModifier(0.0)
                .core(economy)
                .from(p.uniqueId)
                .to(if (toTaxAccount) cacheTaxAccount?.uniqueId else null)
                .amount(createCost)
                .currency(plugin.currency)
                .world(shop.location.world)
                .build()
            if (!transaction.failSafeCommit()) {
                if (transaction.steps == EconomyTransaction.TransactionSteps.CHECK) {
                    plugin.text().of(p, "you-cant-afford-a-new-shop",
                        format(createCost, shop.location.world, shop.currency).orEmpty()).send()
                } else {
                    plugin.text().of(p, "purchase-failed").send()
                    plugin.logger.severe("EconomyTransaction Failed, last error:" + transaction.lastError)
                    plugin.logger.severe("Tips: If you see any economy plugin name appears above, please don't ask QuickShop support. Contact with developer of economy plugin. QuickShop didn't process the transaction, we only receive the transaction result from your economy plugin.")
                }
                return
            }
            economyTransaction = transaction
        }

        if (!createShop(shop, info, economyTransaction)) {
            refundFailedCreation(economyTransaction, shop.location)
            return
        }
        if (!plugin.config.getBoolean("shop.lock")) plugin.text().of(p, "shops-arent-locked").send()
        // 隣が買い取りショップなら売値より高くないか知らせる
        if (shop.isDoubleShop) {
            val nextTo = shop.attachedShop
            if (nextTo != null && nextTo.price > shop.price) plugin.text().of(p, "buying-more-than-selling").send()
        }
        // ダブルチェストの相方も更新する
        if (shop.isRealDouble) shop.attachedShop?.refresh()
        // 表示アイテムを確実に出す
        shop.refresh()
    }

    @Deprecated("Use actionSell(UUID, Inventory, AbstractEconomy, Info, Shop, int).")
    fun actionSell(p: Player, eco: AbstractEconomy, info: SimpleInfo, shop: Shop, amount: Int) {
        Util.ensureThread(false)
        actionSell(p.uniqueId, p.inventory, eco, info, shop, amount)
    }

    /**
     * プレイヤーがショップ（販売ショップ）から買う取引。
     */
    fun actionSell(seller: UUID, sellerInventory: Inventory, eco: AbstractEconomy, info: Info, shop: Shop, amount: Int) {
        Util.ensureThread(false)
        runExclusiveTrade(seller, shop) { sellLocked(seller, sellerInventory, eco, info, shop, amount) }
    }

    private fun sellLocked(seller: UUID, sellerInventory: Inventory, eco: AbstractEconomy, info: Info, shop: Shop, amount: Int) {
        if (shopIsNotValid(seller, info, shop)) return
        if (!isValidTradeAmount(amount, shop.item.amount)) {
            plugin.text().of(seller, if (amount < 1) "negative-amount" else "purchase-failed").send()
            return
        }
        val stock = shop.remainingStock.let { if (it == -1) 10000 else it }
        if (stock < amount) {
            plugin.text().of(seller, "shop-stock-too-low", stock.toString(), MsgUtil.getTranslateText(shop.item)).send()
            return
        }
        val playerSpace = Util.countSpace(sellerInventory, shop)
        if (amount > playerSpace) {
            plugin.text().of(seller, "not-enough-space", playerSpace.toString()).send()
            return
        }

        // 販売: プレイヤー -> ショップ所有者
        val taxModifier = getTax(shop, seller)
        val total = purchaseTotal(shop, seller, sellerInventory, amount, taxModifier) ?: return
        val world = shop.location.world
        val builder = EconomyTransaction.builder()
            .allowLoan(plugin.config.getBoolean("shop.allow-economy-loan", false))
            .core(eco)
            .from(seller)
            .amount(total)
            .taxModifier(taxModifier)
            .taxAccount(taxAccountFor(shop))
            .world(world)
            .currency(shop.currency)
        val transaction = builder.to(if (paysOwner(shop)) shop.owner else null).build()
        if (!transaction.failSafeCommit()) {
            if (transaction.steps == EconomyTransaction.TransactionSteps.CHECK) {
                plugin.text().of(seller, "you-cant-afford-to-buy",
                    format(total, world, shop.currency).orEmpty(),
                    format(eco.getBalance(seller, world, shop.currency), world, shop.currency).orEmpty()).send()
            } else {
                plugin.text().of(seller, "purchase-failed").send()
                plugin.logger.severe("EconomyTransaction Failed, last error:" + transaction.lastError)
            }
            return
        }

        val player = plugin.server.getPlayer(seller)
        if (!completeTradeItems(shop, info, seller, sellerInventory, player, amount, true, transaction)) return

        val traderName = player?.name ?: seller.toString()
        val itemCount = (amount * shop.item.amount).toString()
        val ownerIncome = formatter.format(CalculateUtil.multiply(CalculateUtil.subtract(1.0, taxModifier), total), shop)
        val message = if (plugin.config.getBoolean("show-tax")) {
            LocalizedMessagePair.of("player-bought-from-your-store-tax", traderName, itemCount,
                MsgUtil.getTranslateText(shop.item), ownerIncome,
                formatter.format(CalculateUtil.multiply(taxModifier, total), shop))
        } else {
            LocalizedMessagePair.of("player-bought-from-your-store", traderName, itemCount,
                MsgUtil.getTranslateText(shop.item), ownerIncome)
        }
        notifyStaff(shop, message)
        if (stock == amount) {
            notifyStaff(shop, LocalizedMessagePair.of("shop-out-of-stock",
                shop.location.blockX.toString(), shop.location.blockY.toString(), shop.location.blockZ.toString(),
                MsgUtil.getTranslateText(shop.item)))
        }
        sendPurchaseSuccess(seller, shop, amount, total)
        plugin.server.pluginManager.callEvent(ShopSuccessPurchaseEvent(shop, seller, sellerInventory, amount, total, taxModifier))
    }

    /** 取引額を計算し、アドオンによる変更後も有効な値か確かめる。無効なら通知して null を返す */
    private fun purchaseTotal(shop: Shop, trader: UUID, inventory: Inventory, amount: Int, taxModifier: Double): Double? {
        val total = CalculateUtil.multiply(amount.toDouble(), shop.price)
        if (!total.isFinite() || !taxModifier.isFinite() || taxModifier < 0 || taxModifier >= 1) {
            plugin.text().of(trader, "purchase-failed").send()
            return null
        }
        val event = ShopPurchaseEvent(shop, trader, inventory, amount, total)
        if (Util.fireCancellableEvent(event)) return null
        // アドオンが金額を変更できる
        val adjusted = event.total
        if (!adjusted.isFinite() || adjusted < 0) {
            plugin.text().of(trader, "purchase-failed").send()
            return null
        }
        return adjusted
    }

    private fun taxAccountFor(shop: Shop): Trader? =
        shop.taxAccount?.let { Trader.adapt(PlayerFinder.findOfflinePlayerByUUID(it)) } ?: cacheTaxAccount

    /** 無制限ショップは設定で許可された場合だけ所有者の口座を使う */
    private fun paysOwner(shop: Shop): Boolean =
        !shop.isUnlimited || plugin.config.getBoolean("shop.pay-unlimited-shop-owners")

    private fun notifyStaff(shop: Shop, message: LocalizedMessagePair) {
        val container = ShopTransactionMessageContainer.ofLocalizedMessageWithItem(message, Util.serialize(shop.item), null)
        MsgUtil.send(shop, shop.owner, container)
        if (plugin.config.getBoolean("shop.sending-stock-message-to-staffs")) {
            for (staff in shop.moderator.staffs) MsgUtil.send(shop, staff, container)
        }
    }

    /**
     * 取引はショップのリージョンスレッドで、取引者のインベントリも同じスレッドが所有している場合だけ実行する。
     * 同じショップへの取引がイベントリスナー等から再入した場合は二重取引を防ぐため拒否する。
     */
    private fun runExclusiveTrade(trader: UUID, shop: Shop, trade: () -> Unit) {
        val location = shop.location
        val player = plugin.server.getPlayer(trader)
        if (!location.isWorldLoaded || !Bukkit.isOwnedByCurrentRegion(location) ||
            (player != null && !Bukkit.isOwnedByCurrentRegion(player))
        ) {
            plugin.text().of(trader, "not-looking-at-shop").send()
            return
        }
        val key = shop.runtimeRandomUniqueId
        if (!tradingShops.add(key)) {
            plugin.text().of(trader, "purchase-failed").send()
            return
        }
        try {
            trade()
        } finally {
            tradingShops.remove(key)
        }
    }

    /**
     * 決済後にアイテムを移動する。移動できなかった場合（ショップの削除・差し替えを含む）は決済を取り消す。
     */
    private fun completeTradeItems(
        shop: Shop, info: Info, trader: UUID, inventory: Inventory, player: Player?, amount: Int,
        playerReceives: Boolean, transaction: EconomyTransaction
    ): Boolean {
        var moved = false
        try {
            if (!shop.isDeleted && !info.hasChanged(shop)) {
                if (shop is ContainerShop) {
                    moved = ShopInventoryTransfer.move(shop, inventory, amount, playerReceives, plugin.logger)
                } else {
                    val dropLocation = player?.location ?: shop.location
                    if (playerReceives) {
                        shop.sell(trader, inventory, dropLocation, amount)
                    } else {
                        shop.buy(trader, inventory, dropLocation, amount)
                    }
                    moved = true
                }
            }
        } catch (failure: RuntimeException) {
            plugin.logger.log(Level.WARNING, "Item transfer failed for shop at ${shop.location}", failure)
        }
        if (!moved) {
            try {
                if (!transaction.compensateCompletedTransaction()) {
                    plugin.logger.severe("Could not fully reverse payment for a failed item transfer at ${shop.location}")
                }
            } catch (failure: RuntimeException) {
                plugin.logger.log(Level.SEVERE, "Could not reverse payment for shop at ${shop.location}", failure)
            }
            plugin.text().of(trader, "purchase-failed").send()
            return false
        }
        shop.setSignText()
        if (shop is ContainerShop) shop.attachedShop?.setSignText()
        return true
    }

    /**
     * Send a purchaseSuccess message for a player.
     *
     * @param purchaser Target player
     * @param shop      Target shop
     * @param amount    Trading item amounts.
     */
    override fun sendPurchaseSuccess(purchaser: UUID, shop: Shop, amount: Int, total: Double) {
        val sender = Bukkit.getPlayer(purchaser) ?: return
        sendTradeResult(sender, shop, amount, total, "menu.successful-purchase", emptyList())
    }

    override fun sendSellSuccess(seller: UUID, shop: Shop, amount: Int, total: Double) {
        val sender = Bukkit.getPlayer(seller) ?: return
        val details = ArrayList<String>()
        if (plugin.config.getBoolean("show-tax")) {
            val tax = getTax(shop, seller)
            if (tax != 0.0) {
                details += if (seller == shop.owner) {
                    plugin.text().of(sender, "menu.sell-tax-self").forLocale()
                } else {
                    plugin.text().of(sender, "menu.sell-tax", format(tax * total, shop)).forLocale()
                }
            }
        }
        sendTradeResult(sender, shop, amount, total, "menu.successfully-sold", details)
    }

    private fun sendTradeResult(player: Player, shop: Shop, quantity: Int, total: Double, title: String, details: List<String>) {
        val item = shop.item
        val lines = ArrayList<String>(details.size + 1)
        lines += plugin.text().of(player, "menu.item-name-and-price", (quantity.toLong() * item.amount).toString(),
            MsgUtil.getTranslateText(item), format(total, shop)).forLocale()
        lines += details
        NegiShopInventory.openTradeResult(plugin, player, item, plugin.text().of(player, title).forLocale(), lines)
    }

    override fun sendShopInfo(p: Player, shop: Shop) {
        val available = if (shop.isSelling) shop.remainingStock else shop.remainingSpace
        NegiShopInventory.openProduct(plugin, p, shop, format(shop.price, shop), available)
    }

    private fun isValidTradeAmount(quantity: Int, bundleSize: Int): Boolean =
        quantity > 0 && bundleSize > 0 && quantity <= Int.MAX_VALUE / bundleSize

    override fun shopIsNotValid(uuid: UUID, info: Info, shop: Shop): Boolean =
        shopIsNotValid(plugin.server.getPlayer(uuid), info, shop)

    private fun shopIsNotValid(p: Player?, info: Info, shop: Shop): Boolean {
        if (plugin.economy == null) {
            MsgUtil.sendDirectMessage(p, "Error: Economy system not loaded, type /qs main command to get details.")
            return true
        }
        if (!Util.canBeShop(info.location.block)) {
            plugin.text().of(p, "chest-was-removed").send()
            return true
        }
        if (!shop.price.isFinite() || shop.price < 0) {
            plugin.text().of(p, "purchase-failed").send()
            return true
        }
        if (info.hasChanged(shop)) {
            plugin.text().of(p, "shop-has-changed").send()
            return true
        }
        return false
    }

    /**
     * 入力された数量（または「全部」を表す語）を、実行時点のサーバー側の状態で解釈して取引する。
     */
    private fun actionTrade(p: Player, info: Info, message: String) {
        Util.ensureThread(false)
        if (!QuickShop.getPermissionManager().hasPermission(p, "quickshop.use")) {
            plugin.text().of(p, "no-permission").send()
            return
        }
        val eco = plugin.economy
        if (eco == null) {
            MsgUtil.sendDirectMessage(p, "Error: Economy system not loaded, type /qs main command to get details.")
            return
        }
        val result = (plugin.integrationHelper as SimpleIntegrationManager).callIntegrationsCanTrade(p, info.location)
        if (!result.isSuccess) {
            plugin.text().of(p, "integrations-check-failed-trade", result.message).send()
            Util.debugLog("Cancel by integrations.")
            return
        }
        // 削除・差し替えされていないか、操作したショップを取り直して確かめる
        val shop = getShop(info.location)
        if (shop == null || !Util.canBeShop(info.location.block)) {
            plugin.text().of(p, "chest-was-removed").send()
            return
        }
        if (p.gameMode == GameMode.CREATIVE && plugin.config.getBoolean("shop.disable-creative-mode-trading")) {
            plugin.text().of(p, "trading-in-creative-mode-is-disabled").send()
            return
        }
        if (info.hasChanged(shop)) {
            plugin.text().of(p, "shop-has-changed").send()
            return
        }
        val tradeAll = message.equals(plugin.config.getString("shop.word-for-trade-all-items", "all"), ignoreCase = true)
        when {
            shop.isBuying -> {
                val amount = parseAmount(p, message) ?: (if (tradeAll) amountToSellAll(p, eco, shop) else null) ?: return
                actionBuy(p.uniqueId, p.inventory, eco, info, shop, amount)
            }
            shop.isSelling -> {
                val amount = parseAmount(p, message) ?: (if (tradeAll) amountToBuyAll(p, eco, shop) else null) ?: return
                actionSell(p.uniqueId, p.inventory, eco, info, shop, amount)
            }
            else -> {
                plugin.text().of(p, "shop-purchase-cancelled").send()
                plugin.logger.warning("Shop data broken? Loc:${shop.location}")
            }
        }
    }

    /**
     * 数字だけの入力を数量として読む。数字でも「全部」でもなければ通知する。
     * 数量でなければ null を返す（「全部」の判定は呼び出し側）。
     */
    private fun parseAmount(p: Player, message: String): Int? {
        if (message.isEmpty() || !message.all { Character.isDigit(it) }) {
            if (!message.equals(plugin.config.getString("shop.word-for-trade-all-items", "all"), ignoreCase = true)) {
                // 数字か「全部」の語を入力するよう伝える
                plugin.text().of(p, "not-a-integer", message).send()
                Util.debugLog("Receive the chat $message and it format failed: $message")
            }
            return null
        }
        return message.toIntOrNull() ?: run {
            Util.debugLog("For input string: \"$message\"")
            plugin.text().of(p, "not-a-number", message).send()
            null
        }
    }

    /** 買い取りショップへ「全部」売る場合の数量。売れない場合は理由を通知して null */
    private fun amountToSellAll(p: Player, eco: AbstractEconomy, shop: Shop): Int? {
        val shopHaveSpaces = Util.countSpace((shop as ContainerShop).inventory, shop)
        val invHaveItems = Util.countItems(p.inventory, shop)
        val world = shop.location.world
        val ownerBalance = eco.getBalance(shop.owner, world, shop.currency)
        val ownerCanAfford = if (shop.price != 0.0) (ownerBalance / shop.price).toInt() else Int.MAX_VALUE
        val amount = if (shop.isAlwaysCountingContainer || !shop.isUnlimited) {
            minOf(shopHaveSpaces, invHaveItems, ownerCanAfford)
        } else {
            // 無制限ショップでも所有者へ支払う設定なら、所有者の残高で上限を決める
            val items = Util.countItems(p.inventory, shop)
            if (plugin.config.getBoolean("shop.pay-unlimited-shop-owners")) minOf(items, ownerCanAfford) else items
        }
        if (amount >= 1) return amount
        when {
            shopHaveSpaces == 0 -> plugin.text().of(p, "shop-has-no-space", shopHaveSpaces.toString(),
                MsgUtil.getTranslateText(shop.item)).send()
            ownerCanAfford == 0 && paysOwner(shop) -> plugin.text().of(p, "the-owner-cant-afford-to-buy-from-you",
                format(shop.price, world, shop.currency).orEmpty(), format(ownerBalance, world, shop.currency).orEmpty()).send()
            else -> plugin.text().of(p, "you-dont-have-that-many-items", amount.toString(),
                MsgUtil.getTranslateText(shop.item)).send()
        }
        return null
    }

    /** 販売ショップから「全部」買う場合の数量。買えない場合は理由を通知して null */
    private fun amountToBuyAll(p: Player, eco: AbstractEconomy, shop: Shop): Int? {
        val shopHaveItems = shop.remainingStock
        val invHaveSpaces = Util.countSpace(p.inventory, shop)
        val counted = shop.isAlwaysCountingContainer || !shop.isUnlimited
        // 無制限ショップは在庫ではなく空きスロットだけで決める
        var amount = if (counted) minOf(shopHaveItems, invHaveSpaces) else invHaveSpaces
        val price = shop.price
        val world = shop.location.world
        val balance = eco.getBalance(p.uniqueId, world, shop.currency)
        amount = minOf(amount, floor(balance / price).toInt())
        if (amount >= 1) return amount
        when {
            counted && shopHaveItems < 1 -> plugin.text().of(p, "shop-stock-too-low", shop.remainingStock.toString(),
                MsgUtil.getTranslateText(shop.item)).send()
            invHaveSpaces <= 0 -> plugin.text().of(p, "not-enough-space", invHaveSpaces.toString()).send()
            else -> plugin.text().of(p, "you-cant-afford-to-buy", format(price, world, shop.currency).orEmpty(),
                format(balance, world, shop.currency).orEmpty()).send()
        }
        return null
    }

    fun findShopIncludeAttached(loc: Location, fromAttach: Boolean): Shop? {
        var shop = getShop(loc)
        // 見つからなければ隣接するショップを探す
        if (shop == null) {
            val block = loc.block
            if (!Util.isShoppables(block.type)) return null
            if (!fromAttach) {
                if (Util.isWallSign(block.type)) {
                    val attached = Util.getAttached(block)
                    if (attached != null) shop = findShopIncludeAttached(attached.location, true)
                } else {
                    // 性能のためスナップショットを取らない
                    if (block.getState(false) !is Container) return null
                    val half = Util.getSecondHalf(block)
                    if (half != null) shop = getShop(half.location)
                }
            }
        }
        plugin.shopCache?.setCache(loc, shop)
        return shop
    }

    /**
     * Change the owner to unlimited shop owner.
     * It defined in configuration.
     */
    override fun migrateOwnerToUnlimitedShopOwner(shop: Shop) {
        shop.owner = checkNotNull(cacheUnlimitedShopAccount) { "unlimited-shop-owner-change is disabled" }.uniqueId
        shop.setSignText()
    }

    override fun getPriceLimiter(): PriceLimiter = priceLimiter

    inner class ShopIterator : Iterator<Shop> {
        private val delegate = shops.values.asSequence()
            .flatMap { it.values.asSequence() }
            .flatMap { it.values.asSequence() }
            .iterator()

        /**
         * Returns true if there is still more shops to iterate over.
         */
        override fun hasNext(): Boolean = delegate.hasNext()

        /**
         * Fetches the next shop. Throws NoSuchElementException if there are no more shops.
         */
        override fun next(): Shop = delegate.next()
    }
}
