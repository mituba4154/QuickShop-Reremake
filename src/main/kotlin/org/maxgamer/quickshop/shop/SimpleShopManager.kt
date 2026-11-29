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
import com.google.gson.JsonObject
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
import org.bukkit.block.Sign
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
import org.maxgamer.quickshop.api.event.ShopTaxEvent
import org.maxgamer.quickshop.api.shop.Info
import org.maxgamer.quickshop.api.shop.PriceLimiter
import org.maxgamer.quickshop.api.shop.PriceLimiterStatus
import org.maxgamer.quickshop.api.shop.Shop
import org.maxgamer.quickshop.api.shop.ShopAction
import org.maxgamer.quickshop.api.shop.ShopChunk
import org.maxgamer.quickshop.api.shop.ShopManager
import org.maxgamer.quickshop.api.shop.ShopType
import org.maxgamer.quickshop.economy.EconomyIdentity
import org.maxgamer.quickshop.economy.Trader
import org.maxgamer.quickshop.integration.SimpleIntegrationManager
import org.maxgamer.quickshop.localization.LocalizedMessagePair
import org.maxgamer.quickshop.shop.trade.OwnerThreads
import org.maxgamer.quickshop.shop.trade.TradeCoordinator
import org.maxgamer.quickshop.shop.trade.TradeKind
import org.maxgamer.quickshop.util.CalculateUtil
import org.maxgamer.quickshop.util.MsgUtil
import org.maxgamer.quickshop.util.PlayerFinder
import org.maxgamer.quickshop.util.Util
import org.maxgamer.quickshop.util.economyformatter.EconomyFormatter
import org.maxgamer.quickshop.util.reload.ReloadResult
import org.maxgamer.quickshop.util.reload.ReloadStatus
import org.maxgamer.quickshop.util.reload.Reloadable
import java.math.BigDecimal
import java.util.UUID
import java.util.concurrent.CompletableFuture
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.TimeUnit
import java.util.logging.Level
import kotlin.math.floor

/**
 * Manage a lot of shops.
 *
 * 取引（[actionTrade] → [actionBuy]/[actionSell]）はチャット・コマンド・NegiLib インベントリのどの経路からも
 * [handleActionInput] を通り、[TradeCoordinator] の段階的な処理（プレイヤー段・ショップ段・経済段）で進む。
 * Folia でプレイヤーとショップが別リージョンにあっても取引でき、Paper では従来どおり同じティックで完結する。
 */
class SimpleShopManager(private val plugin: QuickShop) : ShopManager, Reloadable {
    /**
     * Returns a map of World - Chunk - Shop
     */
    override val shops: MutableMap<String, MutableMap<ShopChunk, MutableMap<Location, Shop>>> = ConcurrentHashMap()

    /**
     * Get all loaded shops.
     */
    override val loadedShops: MutableSet<Shop> = ConcurrentHashMap.newKeySet()

    /**
     * @return Returns the Map. Info contains what their last question etc was.
     */
    override val actions: MutableMap<UUID, Info> = ConcurrentHashMap()

    /** 段階的な取引の進行役（ショップ単位・プレイヤー単位の排他、ジャーナル、受け取り待ちを含む） */
    val tradeCoordinator = TradeCoordinator(plugin, this)

    // 作成費の徴収結果を待っているショップの位置（ブロック座標）と作成者
    private val pendingCreations: MutableMap<Location, UUID> = ConcurrentHashMap()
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
    private lateinit var simplePriceLimiter: SimplePriceLimiter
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
        simplePriceLimiter = SimplePriceLimiter(plugin)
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
            // 作成費の徴収を待っている作成も数える（徴収の間に次のショップを作って上限を超えないように）
            val owned = (if (useOldCanBuildAlgorithm) playerShops.size else playerShops.count { !it.isUnlimited }) +
                pendingCreations.values.count { it == p.uniqueId }
            val max = plugin.getShopLimit(p)
            if (owned + 1 > max) {
                plugin.text().of(p, "reached-maximum-can-create", owned.toString(), max.toString()).send()
                return false
            }
        }
        return !Util.fireCancellableEvent(ShopPreCreateEvent(p, b.location))
    }

    /**
     * Returns a new shop iterator object, allowing iteration over shops easily, instead of sorting
     * through a 3D map.
     */
    override val shopIterator: Iterator<Shop>
        get() = ShopIterator()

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

    private fun processWaterLoggedSign(signBlock: Block, face: BlockFace) {
        val signBlockData = Bukkit.createBlockData(Util.getSignMaterial())
        if (signBlockData is Waterlogged) signBlockData.isWaterlogged = signBlock.type == Material.WATER
        if (signBlockData is WallSign) {
            signBlockData.facing = face
        } else {
            plugin.logger.warning("Sign material ${signBlockData.material.name} is not a WallSign.")
        }
        signBlock.setBlockData(signBlockData, false)
    }

    private fun signFace(shop: Location, sign: Location): BlockFace? =
        BlockFace.entries.firstOrNull {
            it.modY == 0 && kotlin.math.abs(it.modX) + kotlin.math.abs(it.modZ) == 1 &&
                shop.world == sign.world && shop.blockY == sign.blockY &&
                shop.blockX + it.modX == sign.blockX && shop.blockZ + it.modZ == sign.blockZ
        }

    /**
     * Create a shop use Shop and Info object.
     *
     * @param shop The shop object
     * @param info The info object
     */
    override fun createShop(shop: Shop, info: Info) {
        check(!pendingCreations.containsKey(Util.getBlockLocation(shop.location))) { "A shop creation is already pending" }
        val signNotOwned = autoSign && info.signBlock?.let { !Bukkit.isOwnedByCurrentRegion(it) } == true
        check(!signNotOwned || plugin.config.getBoolean("shop.allow-shop-without-space-for-sign")) {
            "The synchronous createShop API requires ownership of its sign block"
        }
        if (!createShop(shop, info, null, signPrepared = signNotOwned)) {
            plugin.logger.warning("Could not create shop at ${shop.location}")
        }
    }

    private fun createShop(shop: Shop, info: Info, fee: CreationFee?, signPrepared: Boolean = false,
                           onFailure: () -> Unit = {}): Boolean {
        Util.ensureThread(false)
        check(Bukkit.isOwnedByCurrentRegion(shop.location)) { "createShop must run on the shop's region" }
        val playerId = shop.owner
        if (plugin.server.getPlayer(playerId) == null) return false
        val signBlock = info.signBlock
        if (signBlock != null && autoSign && !signPrepared) {
            val face = signFace(shop.location, signBlock.location)
            if (face != null && Bukkit.isOwnedByCurrentRegion(signBlock) &&
                (signBlock.type.isAir || signBlock.type == Material.WATER)) {
                processWaterLoggedSign(signBlock, face)
            } else if (!plugin.config.getBoolean("shop.allow-shop-without-space-for-sign")) {
                plugin.text().of(playerId, "failed-to-put-sign").send()
                Util.debugLog("Sign cannot placed cause no enough space(Not air block)")
                return false
            }
        }
        val location = shop.location.clone()
        val worldName = location.world.name
        addShop(worldName, shop)
        shop.onLoad()
        shop.setSignText()
        plugin.databaseHelper.createShop(shop, fee?.let { Runnable { it.record("SHOP_SAVED", true) } }) { failure ->
            plugin.logger.log(Level.WARNING, "Could not save a new shop at $location", failure)
            if (location.isWorldLoaded) {
                // 保存に失敗したショップはそのリージョンで取り消し、作成費を返す
                Bukkit.getRegionScheduler().execute(plugin, location) {
                    val local = getShops(worldName, location.blockX shr 4, location.blockZ shr 4)
                    if (local != null && local[location] === shop && !shop.isDeleted) {
                        shop.delete(true)
                        if (shop.isDeleted) {
                            onFailure()
                            refundFailedCreation(fee, location)
                        }
                    }
                }
            }
            plugin.text().of(playerId, "shop-creation-failed").send()
        }
        return true
    }

    private class CreationFee(
        val transaction: EconomyTransaction,
        val record: (String, Boolean) -> CompletableFuture<Unit>
    ) {
        val refundStarted = AtomicBoolean()
    }

    /** 既知の徴収結果を取り消す。プロバイダー結果が不明な場合は取引 ID で照合する。 */
    private fun refundFailedCreation(fee: CreationFee?, location: Location) {
        if (fee == null || !fee.refundStarted.compareAndSet(false, true)) return
        val transaction = fee.transaction
        fee.record("REFUND_PENDING", false)
            .thenCompose { transaction.compensateCompletedTransactionAsync() }
            .whenComplete { reversed, failure ->
                fee.record(if (reversed == true) "REFUNDED" else "RECOVERY_REQUIRED", reversed == true)
                if (reversed != true) {
                    plugin.logger.log(Level.SEVERE,
                        "Could not reverse the shop creation fee at $location (payer=${transaction.from}, amount=${transaction.amount}).",
                        failure)
                }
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
        // Location#getChunk はチャンクを同期読み込みし、所有スレッド外（WorldEdit 等）からは例外になるため座標だけで引く
        val inChunk = getShops(loc.world.name, loc.blockX shr 4, loc.blockZ shr 4) ?: return null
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
        plugin.shopInventory.openCreation(player, info.item, selectType, buying, presetPrice,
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
            // 距離はプレイヤーのスレッドで確かめる（ショップから 5 ブロック以内）。リージョンが違うことだけでは断らない
            if (!location.isWorldLoaded || location.world != p.world || location.distanceSquared(p.location) > 25) {
                plugin.text().of(p, "not-looking-at-shop").send()
                return@Runnable
            }
            when (info.action) {
                ShopAction.CREATE, ShopAction.CREATE_TYPE_INPUT -> {
                    if (info.action == ShopAction.CREATE) actionCreate(p, info, finalMessage) else selectCreateType(p, info, finalMessage)
                }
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

    /** ワールドが読み込まれていない間に削除したショップの看板を、チャンクの読み込み時に撤去する */
    val pendingSignCleanup = PendingSignCleanup(plugin).also { it.load() }

    /**
     * ワールドが読み込まれていないショップの登録されたワールド名（Location からは取れないため登録表から探す）。
     * 見つからなければ null。
     */
    internal fun registeredWorldOf(shop: Shop): String? =
        shops.entries.firstOrNull { (_, chunks) -> chunks.values.any { inChunk -> inChunk.values.any { it === shop } } }?.key

    /** 未ロードのワールドのショップを、ブロックに触れずに登録表から外す */
    internal fun removeFromUnloadedWorld(world: String, shop: Shop) {
        shops[world]?.values?.forEach { inChunk -> inChunk.entries.removeIf { it.value === shop } }
    }

    /**
     * Get a players all shops.
     *
     * Make sure you have caching this, because this need a while to get player's all shops
     */
    override fun getPlayerAllShops(playerUUID: UUID): MutableList<Shop> =
        allShops.filterTo(ArrayList(10)) { it.owner == playerUUID }

    /**
     * Returns all shops in the whole database, include unloaded.
     *
     * Make sure you have caching this, because this need a while to get all shops
     */
    override val allShops: MutableList<Shop>
        get() {
            val all = ArrayList<Shop>()
            for (inWorld in shops.values) {
                for (inChunk in inWorld.values) all.addAll(inChunk.values)
            }
            return all
        }

    /**
     * Get the all shops in the world.
     */
    override fun getShopsInWorld(world: World): MutableList<Shop> = allShops.filterTo(ArrayList()) {
        val location = it.location
        location.isWorldLoaded && location.world == world
    }

    /**
     * プレイヤーがショップ（買い取りショップ）へ売る取引。
     *
     * 段階的に進むため、この呼び出しから戻った時点で取引が終わっているとは限らない（Paper では通常その場で終わる）。
     * [buyerInventory] がプレイヤー本人のものならプレイヤーのスレッド、独自のインベントリならショップのスレッドで扱う。
     */
    fun actionBuy(buyer: UUID, buyerInventory: Inventory, eco: AbstractEconomy, info: Info, shop: Shop, amount: Int) {
        Util.ensureThread(false)
        tradeCoordinator.start(TradeKind.PLAYER_SELLS, buyer, buyerInventory, eco, info, shop, amount)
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
        val player = plugin.server.getPlayer(p)
        check(Bukkit.isOwnedByCurrentRegion(shop.location) && (player == null || Bukkit.isOwnedByCurrentRegion(player))) {
            "getTax must run on the region owning the shop and the online player"
        }
        return getTax(shop, p, player?.let(::taxExemptions))
    }

    /** プレイヤーがオンラインなら権限を取得し、税イベントをショップ側で実行する。 */
    fun getTaxAsync(shop: Shop, playerId: UUID): CompletableFuture<Double> {
        val result = CompletableFuture<Double>()
        val position = shop.location.clone()
        fun calculate(exemptions: TaxExemptions?) {
            OwnerThreads.atLocation(plugin, position, {
                try {
                    result.complete(getTax(shop, playerId, exemptions))
                } catch (failure: RuntimeException) {
                    result.completeExceptionally(failure)
                }
            }, { result.completeExceptionally(IllegalStateException("The shop region is unavailable")) })
        }
        OwnerThreads.forPlayer(plugin, playerId, { player ->
            try {
                calculate(taxExemptions(player))
            } catch (failure: RuntimeException) {
                result.completeExceptionally(failure)
            }
        }, { calculate(null) })
        return result
    }

    internal data class TaxExemptions(val allShops: Boolean, val unlimitedShops: Boolean)

    internal fun taxExemptions(player: Player): TaxExemptions {
        val permissions = QuickShop.getPermissionManager()
        return TaxExemptions(permissions.hasPermission(player, "quickshop.tax"),
            permissions.hasPermission(player, "quickshop.tax.bypassunlimited"))
    }

    internal fun getTax(shop: Shop, p: UUID, exemptions: TaxExemptions?): Double {
        var tax = plugin.config.getDouble("tax")
        if (exemptions?.allShops == true || (shop.isUnlimited && exemptions?.unlimitedShops == true)) tax = 0.0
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
        check(Bukkit.isOwnedByCurrentRegion(p)) { "actionCreate must start on the player's thread" }
        val permissions = QuickShop.getPermissionManager()
        val type = info.shopType
        val permission = if (type == ShopType.BUYING) "quickshop.create.buy" else "quickshop.create.sell"
        val bypass = info.isBypassed
        if (!bypass && !permissions.hasPermission(p, permission)) {
            plugin.text().of(p, "no-permission").send()
            return
        }
        val economy = plugin.economy
        if (economy == null) {
            MsgUtil.sendDirectMessage(p, "Error: Economy system not loaded, type /qs main command to get details.")
            return
        }
        val price = message.toDoubleOrNull()
        if (price == null) {
            plugin.text().of(p, "not-a-number", message).send()
            return
        }
        val item = info.item.clone()
        val stackAllowed = plugin.isAllowStack && permissions.hasPermission(p, "quickshop.create.stacks")
        if (plugin.isAllowStack && !stackAllowed) item.amount = 1
        val priceCheckResult = priceLimiter.check(item, price)
        if (priceCheckResult.status != PriceLimiterStatus.PASS) {
            priceCheckResult.sendErrorMsg(plugin, p, message, MsgUtil.getTranslateText(item))
            return
        }
        if (!plugin.isAllowStack) item.amount = 1

        val location = info.location.clone()
        val request = SimpleInfo(location, ShopAction.CREATE, item, info.signBlock, bypass).apply { shopType = type }
        val playerId = p.uniqueId
        val canUseDouble = permissions.hasPermission(p, "quickshop.create.double")
        val canUseEnder = permissions.hasPermission(p, "quickshop.create.enderchest")
        val protectionAlert = p.hasPermission("quickshop.alert")
        val createCost = if (permissions.hasPermission(p, "quickshop.bypasscreatefee")) 0.0
            else plugin.config.getDouble("shop.cost")
        OwnerThreads.atLocation(plugin, location, {
            if (plugin.server.getPlayer(playerId) !== p || !Util.isLoaded(location)) return@atLocation
            if (!checkCreationProtection(p, playerId, request, location, protectionAlert)) return@atLocation
            if (getShop(location) != null || pendingCreations.containsKey(Util.getBlockLocation(location))) {
                plugin.text().of(playerId, "shop-already-owned").send()
                return@atLocation
            }
            if (Util.isBlacklistWorld(location.world)) {
                plugin.text().of(playerId, "disabled-in-this-world").send()
                return@atLocation
            }
            val block = location.block
            if (Util.isDoubleChest(block.blockData) && !canUseDouble) {
                plugin.text().of(playerId, "no-double-chests").send()
                return@atLocation
            }
            if (!Util.canBeShop(block)) {
                plugin.text().of(playerId, "chest-was-removed").send()
                return@atLocation
            }
            if (block.type == Material.ENDER_CHEST && !canUseEnder) return@atLocation

            val shop = ContainerShop(plugin, location, price, item, SimpleShopModerator(playerId), false, type,
                YamlConfiguration(), null, false, null)
            val key = Util.getBlockLocation(location)
            if (pendingCreations.putIfAbsent(key, playerId) != null) {
                plugin.text().of(playerId, "shop-already-owned").send()
                return@atLocation
            }
            val cancel = Runnable {
                pendingCreations.remove(key, playerId)
                plugin.text().of(playerId, "shop-creation-failed").send()
            }
            fun continueCreation(preparedRequest: Info) {
                if (plugin.server.getPlayer(playerId) !== p || !Util.isLoaded(location) || !Util.canBeShop(location.block)) {
                    cancel.run()
                    return
                }
                if (Util.fireCancellableEvent(ShopCreateEvent(shop, playerId))) {
                    pendingCreations.remove(key, playerId)
                    return
                }
                if (createCost <= 0) {
                    finishCreation(p, preparedRequest, shop, null, protectionAlert)
                } else {
                    chargeCreationFee(p, preparedRequest, shop, economy, createCost, protectionAlert)
                }
            }
            val sign = request.signBlock
            if (autoSign && sign != null && !Bukkit.isOwnedByCurrentRegion(sign)) {
                OwnerThreads.atLocation(plugin, sign.location, {
                    val canPlace = canPlaceRemoteSign(location, sign, bypass)
                    if (!canPlace && !plugin.config.getBoolean("shop.allow-shop-without-space-for-sign")) {
                        pendingCreations.remove(key, playerId)
                        plugin.text().of(playerId, "failed-to-put-sign").send()
                    } else {
                        val preparedRequest = if (canPlace) request
                            else SimpleInfo(location, ShopAction.CREATE, item, null, bypass).apply { shopType = type }
                        OwnerThreads.atLocation(plugin, location, { continueCreation(preparedRequest) }, cancel)
                    }
                }, cancel)
            } else {
                val hasSpace = sign?.type?.let { it.isAir || it == Material.WATER } == true
                if (autoSign && !hasSpace && !plugin.config.getBoolean("shop.allow-shop-without-space-for-sign")) {
                    pendingCreations.remove(key, playerId)
                    plugin.text().of(playerId, "failed-to-put-sign").send()
                } else {
                    continueCreation(request)
                }
            }
        }, { plugin.text().of(playerId, "shop-creation-failed").send() })
    }

    private fun checkCreationProtection(player: Player, playerId: UUID, info: Info, location: Location, alert: Boolean): Boolean {
        if (info.isBypassed) return true
        val ownsPlayer = Bukkit.isOwnedByCurrentRegion(player)
        val result = if (ownsPlayer) plugin.permissionChecker.canBuild(player, location)
            else plugin.permissionChecker.canBuildWithoutPlayer(location)
        if (!result.isSuccess) {
            plugin.text().of(playerId, "3rd-plugin-build-check-failed", result.message).send()
            if (alert) plugin.text().of(playerId, "3rd-plugin-build-check-failed-admin", result.message, result.listener).send()
            return false
        }
        val integrations = plugin.integrationHelper as SimpleIntegrationManager
        val integration = if (ownsPlayer) integrations.callIntegrationsCanCreate(player, location)
            else integrations.canCreateWithoutPlayer()
        if (!integration.isSuccess) {
            plugin.text().of(playerId, "integrations-check-failed-create", integration.message).send()
            return false
        }
        return true
    }

    /**
     * 作成費を経済キューで徴収し、成功したらショップの位置を所有するスレッドで作成する。
     * 徴収の間にショップを作れなくなった（ブロックが消えた・別のショップができた・作成者が退出した）場合は返金する。
     */
    private fun chargeCreationFee(p: Player, info: Info, shop: ContainerShop, economy: AbstractEconomy,
                                  createCost: Double, protectionAlert: Boolean) {
        val location = shop.location
        val key = Util.getBlockLocation(location)
        val playerId = shop.owner
        val world = location.world
        val currency = plugin.currency
        val toTaxAccount = plugin.config.getBoolean("shop.cost-goto-tax-account")
        val taxAccount = cacheTaxAccount
        val journal = tradeCoordinator.journal
        val operationId = UUID.randomUUID()
        val worldName = world.name
        val started = AtomicBoolean()
        // 徴収に使う経済サービスと、徴収後の決済内容（復旧時に同じサービス・口座へ戻すため）
        val economyIdentity = EconomyIdentity.of(economy)
        var payment: JsonObject? = null
        fun record(status: String, resolved: Boolean): CompletableFuture<Unit> = journal.recordDurably(JsonObject().apply {
            addProperty("id", operationId.toString())
            addProperty("time", System.currentTimeMillis())
            addProperty("kind", "SHOP_CREATION_FEE")
            economyIdentity?.let { add("economy", it.toJson()) }
            payment?.let { add("payment", it.deepCopy()) }
            addProperty("settlement", status)
            addProperty("trader", playerId.toString())
            addProperty("world", worldName)
            addProperty("x", location.blockX)
            addProperty("y", location.blockY)
            addProperty("z", location.blockZ)
            addProperty("total", createCost)
            addProperty("currency", currency)
            addProperty("closed", resolved || status == "RECOVERY_REQUIRED")
            addProperty("resolved", resolved)
        })
        record("PAYMENT_PENDING", false).thenCompose {
            plugin.economyDispatcher.submit(economy, "shop creation fee $operationId") {
                started.set(true)
                val transaction = EconomyTransaction.builder()
                    .taxAccount(taxAccount)
                    .taxModifier(0.0)
                    .core(economy)
                    .from(playerId)
                    .to(if (toTaxAccount) taxAccount?.uniqueId else null)
                    .amount(createCost)
                    .currency(currency)
                    .world(world)
                    .build()
                transaction to transaction.failSafeCommit()
            }
        }.whenComplete { result, failure ->
            val transaction = result?.first
            if (transaction != null) payment = transaction.toJournal()
            val charged = failure == null && result?.second == true
            val fee = if (charged && transaction != null) CreationFee(transaction, ::record) else null
            val unresolved = (started.get() && failure != null) || transaction?.hasUnreconciledFailure == true
            val status = when {
                charged -> "PAYMENT_CONFIRMED"
                unresolved -> "RECOVERY_REQUIRED"
                else -> "CHARGE_NOT_APPLIED"
            }
            record(status, !charged && !unresolved).whenComplete { _, journalFailure ->
                fun abandon() {
                    pendingCreations.remove(key, playerId)
                    plugin.text().of(playerId, "shop-creation-failed").send()
                    refundFailedCreation(fee, location)
                }
                OwnerThreads.atLocation(plugin, location, {
                    if (!charged || journalFailure != null) {
                        pendingCreations.remove(key, playerId)
                        if (transaction?.steps == EconomyTransaction.TransactionSteps.CHECK && !unresolved) {
                            plugin.text().of(playerId, "you-cant-afford-a-new-shop",
                                format(createCost, world, shop.currency).orEmpty()).send()
                        } else {
                            plugin.text().of(playerId, "purchase-failed").send()
                        }
                        if (unresolved || journalFailure != null) {
                            plugin.logger.log(Level.SEVERE, "Shop creation fee $operationId at $location requires review.",
                                failure ?: journalFailure)
                        }
                        refundFailedCreation(fee, location)
                        return@atLocation
                    }
                    if (getShop(location, true) != null || !Util.isLoaded(location) || !Util.canBeShop(location.block)
                        || !checkCreationProtection(p, playerId, info, location, protectionAlert)) {
                        abandon()
                        return@atLocation
                    }
                    finishCreation(p, info, shop, fee, protectionAlert)
                }, ::abandon)
            }
        }
    }

    private fun canPlaceRemoteSign(shop: Location, sign: Block, bypass: Boolean): Boolean =
        signFace(shop, sign.location) != null && Util.isLoaded(sign.location) &&
            (sign.type.isAir || sign.type == Material.WATER) &&
            (bypass || plugin.permissionChecker.canBuildWithoutPlayer(sign.location).isSuccess)

    /** ショップ座標の予約は、看板とショップの両方の処理が終わるまで保持する。 */
    private fun finishCreation(creator: Player, info: Info, shop: ContainerShop, fee: CreationFee?,
                               protectionAlert: Boolean) {
        val location = shop.location.clone()
        val playerId = shop.owner
        val key = Util.getBlockLocation(location)
        fun cancel() {
            pendingCreations.remove(key, playerId)
            refundFailedCreation(fee, location)
            plugin.text().of(playerId, "shop-creation-failed").send()
        }
        fun register(signPrepared: Boolean, restoreSign: () -> Unit) {
            if (plugin.server.getPlayer(playerId) !== creator || !Util.isLoaded(location) ||
                getShop(location, true) != null || !Util.canBeShop(location.block) ||
                (signPrepared && !checkCreationProtection(creator, playerId, info, location, protectionAlert)) ||
                !createShop(shop, info, fee, signPrepared, restoreSign)) {
                restoreSign()
                cancel()
                return
            }
            pendingCreations.remove(key, playerId)
            afterCreation(playerId, shop)
        }

        val sign = info.signBlock
        if (!autoSign || sign == null || Bukkit.isOwnedByCurrentRegion(sign)) {
            register(false) {}
            return
        }
        val signLocation = sign.location
        val face = signFace(location, signLocation)
        OwnerThreads.atLocation(plugin, signLocation, {
            if (face == null || !canPlaceRemoteSign(location, sign, info.isBypassed)) {
                if (plugin.config.getBoolean("shop.allow-shop-without-space-for-sign")) {
                    OwnerThreads.atLocation(plugin, location, { register(true) {} }, ::cancel)
                } else {
                    cancel()
                }
                return@atLocation
            }
            val original = sign.blockData
            processWaterLoggedSign(sign, face)
            val placed = sign.state as? Sign
            if (placed == null) {
                sign.setBlockData(original, false)
                cancel()
                return@atLocation
            }
            shop.claimShopSign(placed)
            if (!placed.update(false, false)) {
                sign.setBlockData(original, false)
                cancel()
                return@atLocation
            }
            val restore = {
                OwnerThreads.atLocation(plugin, signLocation, {
                    if (Util.isLoaded(signLocation) && plugin.shopManager.getShop(location, true) == null) {
                        val current = sign.state as? Sign
                        val owner = current?.persistentDataContainer?.get(Shop.SHOP_NAMESPACED_KEY, ShopSignPersistentDataType.INSTANCE)
                        if (owner?.equals(location.world.name, location.blockX, location.blockY, location.blockZ) == true) {
                            sign.setBlockData(original, false)
                        }
                    }
                }, {})
            }
            OwnerThreads.atLocation(plugin, location, { register(true, restore) }, {
                restore()
                cancel()
            })
        }, ::cancel)
    }

    private fun afterCreation(playerId: UUID, shop: ContainerShop) {
        if (!plugin.config.getBoolean("shop.lock")) plugin.text().of(playerId, "shops-arent-locked").send()
        // 隣が買い取りショップなら売値より高くないか知らせる
        if (shop.isDoubleShop) {
            val nextTo = shop.attachedShop
            if (nextTo != null && nextTo.price > shop.price) plugin.text().of(playerId, "buying-more-than-selling").send()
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
     * プレイヤーがショップ（販売ショップ）から買う取引。段階的に進む点は [actionBuy] と同じ。
     */
    fun actionSell(seller: UUID, sellerInventory: Inventory, eco: AbstractEconomy, info: Info, shop: Shop, amount: Int) {
        Util.ensureThread(false)
        tradeCoordinator.start(TradeKind.PLAYER_BUYS, seller, sellerInventory, eco, info, shop, amount)
    }

    /**
     * 取引額を計算し、アドオンによる変更後も有効な値か確かめる。無効なら通知して null を返す。
     * ショップのスレッドで呼ぶ（ShopPurchaseEvent を発火する）。
     */
    internal fun purchaseTotal(shop: Shop, trader: UUID, inventory: Inventory, amount: Int, taxModifier: Double): Double? {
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

    /** ショップのスレッドで呼ぶ（ShopTaxAccountGettingEvent を発火することがある） */
    internal fun taxAccountFor(shop: Shop): Trader? =
        shop.taxAccount?.let { Trader.adapt(PlayerFinder.findOfflinePlayerByUUID(it)) } ?: cacheTaxAccount

    /** 無制限ショップは設定で許可された場合だけ所有者の口座を使う */
    internal fun paysOwner(shop: Shop): Boolean =
        !shop.isUnlimited || plugin.config.getBoolean("shop.pay-unlimited-shop-owners")

    internal fun tradeBalance(eco: AbstractEconomy, trader: UUID, shop: Shop): CompletableFuture<Double> {
        val payer = if (shop.isSelling) trader else if (paysOwner(shop)) shop.owner else null
        if (shop.price == 0.0 || payer == null || (shop.isSelling && plugin.config.getBoolean("shop.allow-economy-loan"))) {
            return CompletableFuture.completedFuture(Double.POSITIVE_INFINITY)
        }
        val world = shop.location.world
        val currency = shop.currency
        return plugin.economyDispatcher.submit(eco, "quote for shop trade") { eco.getBalance(payer, world, currency) }
    }

    internal fun affordableTradeAmount(price: Double, balance: Double): Int = when {
        !price.isFinite() || price < 0.0 || balance.isNaN() -> 0
        price == 0.0 || balance == Double.POSITIVE_INFINITY -> Int.MAX_VALUE
        balance <= 0.0 -> 0
        else -> BigDecimal.valueOf(balance).divideToIntegralValue(BigDecimal.valueOf(price))
            .min(BigDecimal.valueOf(Int.MAX_VALUE.toLong())).toInt()
    }

    internal fun withTradeCapacity(shop: Shop, selling: Boolean, accept: (Int) -> Unit) {
        if (shop is ContainerShop) {
            val position = shop.location.clone()
            shop.withTradeCapacity(selling) { capacity ->
                OwnerThreads.atLocation(plugin, position, {
                    if (!shop.isDeleted && shop.isSelling == selling && getShop(position, true) === shop) accept(capacity)
                }, {})
            }
        } else {
            accept(if (selling) shop.remainingStock else shop.remainingSpace)
        }
    }

    internal fun notifyStaff(shop: Shop, message: LocalizedMessagePair) {
        val container = ShopTransactionMessageContainer.ofLocalizedMessageWithItem(message, Util.serialize(shop.item), null)
        MsgUtil.send(shop, shop.owner, container)
        if (plugin.config.getBoolean("shop.sending-stock-message-to-staffs")) {
            for (staff in shop.moderator.staffs) MsgUtil.send(shop, staff, container)
        }
    }

    /**
     * Send a purchaseSuccess message for a player.
     *
     * @param purchaser Target player
     * @param shop      Target shop
     * @param amount    Trading item amounts.
     */
    override fun sendPurchaseSuccess(purchaser: UUID, shop: Shop, amount: Int, total: Double) {
        OwnerThreads.forPlayer(plugin, purchaser,
            { showTradeResult(it, shop, amount, total, "menu.successful-purchase", emptyList()) }, {})
    }

    override fun sendSellSuccess(seller: UUID, shop: Shop, amount: Int, total: Double) {
        OwnerThreads.forPlayer(plugin, seller, { player ->
            val exemptions = taxExemptions(player)
            OwnerThreads.atLocation(plugin, shop.location, {
                val tax = if (plugin.config.getBoolean("show-tax")) getTax(shop, seller, exemptions) else 0.0
                OwnerThreads.forPlayer(plugin, seller, { recipient ->
                    val details = when {
                        tax == 0.0 -> emptyList()
                        seller == shop.owner -> listOf(plugin.text().of(recipient, "menu.sell-tax-self").forLocale())
                        else -> listOf(plugin.text().of(recipient, "menu.sell-tax", format(tax * total, shop)).forLocale())
                    }
                    showTradeResult(recipient, shop, amount, total, "menu.successfully-sold", details)
                }, {})
            }, {})
        }, {})
    }

    /** 取引結果の画面を開く。プレイヤーのスレッドで呼ぶ */
    internal fun showTradeResult(player: Player, shop: Shop, quantity: Int, total: Double, title: String, details: List<String>) {
        val item = shop.item
        val lines = ArrayList<String>(details.size + 1)
        lines += plugin.text().of(player, "menu.item-name-and-price", (quantity.toLong() * item.amount).toString(),
            MsgUtil.getTranslateText(item), format(total, shop)).forLocale()
        lines += details
        plugin.shopInventory.openTradeResult(player, item, plugin.text().of(player, title).forLocale(), lines)
    }

    override fun sendShopInfo(p: Player, shop: Shop) {
        val available = if (shop.isSelling) shop.remainingStock else shop.remainingSpace
        plugin.shopInventory.openProduct(p, shop, format(shop.price, shop), available)
    }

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
     * プレイヤーのスレッドで呼ぶ。ブロックや在庫はショップのスレッドで確かめる。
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
        // 連携プラグインの判定は各プラグインが管理する保護領域のデータを読むだけなので、プレイヤーのスレッドで行う
        val result = (plugin.integrationHelper as SimpleIntegrationManager).callIntegrationsCanTrade(p, info.location)
        if (!result.isSuccess) {
            plugin.text().of(p, "integrations-check-failed-trade", result.message).send()
            Util.debugLog("Cancel by integrations.")
            return
        }
        // 削除・差し替えされていないか、操作したショップを取り直して確かめる（ブロックの確認はショップ段で行う）
        val shop = getShop(info.location, true)
        if (shop == null) {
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
        if (!shop.isBuying && !shop.isSelling) {
            plugin.text().of(p, "shop-purchase-cancelled").send()
            plugin.logger.warning("Shop data broken? Loc:${shop.location}")
            return
        }
        val amount = parseAmount(p, message)
        if (amount != null) {
            trade(p, eco, info, shop, amount)
            return
        }
        if (message.equals(plugin.config.getString("shop.word-for-trade-all-items", "all"), ignoreCase = true)) {
            resolveTradeAll(p, eco, info, shop)
        }
    }

    private fun trade(p: Player, eco: AbstractEconomy, info: Info, shop: Shop, amount: Int) {
        if (shop.isBuying) {
            actionBuy(p.uniqueId, p.inventory, eco, info, shop, amount)
        } else {
            actionSell(p.uniqueId, p.inventory, eco, info, shop, amount)
        }
    }

    /**
     * 「全部」の数量を、ショップ段（在庫・空き）→ 経済段（残高）→ プレイヤー段（所持数・空き）の順に求めてから取引する。
     */
    private fun resolveTradeAll(p: Player, eco: AbstractEconomy, info: Info, shop: Shop) {
        val playerId = p.uniqueId
        val location = info.location
        val buying = shop.isBuying
        OwnerThreads.atLocation(plugin, location, {
            if (shop.isDeleted || getShop(location, true) !== shop || !Util.canBeShop(location.block)) {
                plugin.text().of(playerId, "chest-was-removed").send()
                return@atLocation
            }
            if (info.hasChanged(shop)) {
                plugin.text().of(playerId, "shop-has-changed").send()
                return@atLocation
            }
            withTradeCapacity(shop, !buying) { shopSide ->
                tradeBalance(eco, playerId, shop)
                    .whenComplete { balance, failure ->
                        if (failure != null || balance == null) {
                            plugin.text().of(playerId, "purchase-failed").send()
                            return@whenComplete
                        }
                        OwnerThreads.forPlayer(plugin, playerId, { player ->
                            val amount = if (buying) {
                                amountToSellAll(player, shop, shopSide, balance)
                            } else {
                                amountToBuyAll(player, shop, shopSide, balance)
                            }
                            if (amount != null) trade(player, eco, info, shop, amount)
                        }, {})
                    }
            }
        }, { plugin.text().of(playerId, "chest-was-removed").send() })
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

    /** 買い取りショップへ「全部」売る場合の数量。売れない場合は理由を通知して null（プレイヤーのスレッドで呼ぶ） */
    private fun amountToSellAll(p: Player, shop: Shop, shopHaveSpaces: Int, ownerBalance: Double): Int? {
        val invHaveItems = Util.countItems(p.inventory, shop)
        val world = shop.location.world
        val ownerCanAfford = affordableTradeAmount(shop.price, ownerBalance)
        val amount = minOf(shopHaveSpaces.takeUnless { it == -1 } ?: Int.MAX_VALUE, invHaveItems, ownerCanAfford)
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

    /** 販売ショップから「全部」買う場合の数量。買えない場合は理由を通知して null（プレイヤーのスレッドで呼ぶ） */
    private fun amountToBuyAll(p: Player, shop: Shop, shopHaveItems: Int, balance: Double): Int? {
        val invHaveSpaces = Util.countSpace(p.inventory, shop)
        val price = shop.price
        val world = shop.location.world
        val amount = minOf(shopHaveItems.takeUnless { it == -1 } ?: Int.MAX_VALUE, invHaveSpaces, affordableTradeAmount(price, balance))
        if (amount >= 1) return amount
        when {
            shopHaveItems == 0 -> plugin.text().of(p, "shop-stock-too-low", shopHaveItems.toString(),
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

    override val priceLimiter: PriceLimiter
        get() = simplePriceLimiter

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
