/*
 * This file is a part of project QuickShop, the name is ContainerShop.kt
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
import com.google.gson.JsonObject

import com.lishid.openinv.IOpenInv
import net.kyori.adventure.text.serializer.gson.GsonComponentSerializer
import net.md_5.bungee.chat.ComponentSerializer
import org.bukkit.Bukkit
import org.bukkit.Location
import org.bukkit.Material
import org.bukkit.World
import org.bukkit.block.Block
import org.bukkit.block.BlockFace
import org.bukkit.block.Sign
import org.bukkit.block.data.type.Chest
import org.bukkit.block.sign.Side
import org.bukkit.configuration.ConfigurationSection
import org.bukkit.configuration.file.YamlConfiguration
import org.bukkit.enchantments.Enchantment
import org.bukkit.entity.Player
import org.bukkit.inventory.Inventory
import org.bukkit.inventory.InventoryHolder
import org.bukkit.inventory.ItemStack
import org.bukkit.inventory.meta.Damageable
import org.bukkit.plugin.Plugin
import org.maxgamer.quickshop.QuickShop
import org.maxgamer.quickshop.api.chat.ComponentPackage
import org.maxgamer.quickshop.api.economy.AbstractEconomy
import org.maxgamer.quickshop.api.event.ShopDeleteEvent
import org.maxgamer.quickshop.api.event.ShopInventoryCalculateEvent
import org.maxgamer.quickshop.api.event.ShopInventoryEvent
import org.maxgamer.quickshop.api.event.ShopInventoryPreviewEvent
import org.maxgamer.quickshop.api.event.ShopItemChangeEvent
import org.maxgamer.quickshop.api.event.ShopLoadEvent
import org.maxgamer.quickshop.api.event.ShopModeratorChangedEvent
import org.maxgamer.quickshop.api.event.ShopOwnerNameGettingEvent
import org.maxgamer.quickshop.api.event.ShopPriceChangeEvent
import org.maxgamer.quickshop.api.event.ShopSignUpdateEvent
import org.maxgamer.quickshop.api.event.ShopTaxAccountGettingEvent
import org.maxgamer.quickshop.api.event.ShopTypeChangeEvent
import org.maxgamer.quickshop.api.event.ShopUnloadEvent
import org.maxgamer.quickshop.api.event.ShopUpdateEvent
import org.maxgamer.quickshop.api.shop.AbstractDisplayItem
import org.maxgamer.quickshop.api.shop.BlockPosition
import org.maxgamer.quickshop.api.shop.DisplayType
import org.maxgamer.quickshop.api.shop.PriceLimiterStatus
import org.maxgamer.quickshop.api.shop.Shop
import org.maxgamer.quickshop.api.shop.ShopInfoStorage
import org.maxgamer.quickshop.api.shop.ShopModerator
import org.maxgamer.quickshop.api.shop.ShopType
import org.maxgamer.quickshop.chat.platform.minedown.BungeeQuickChat
import org.maxgamer.quickshop.chat.platform.minedown.BungeeQuickChat.Companion.fromLegacyText
import org.maxgamer.quickshop.shop.trade.OwnerThreads
import org.maxgamer.quickshop.util.MsgUtil
import org.maxgamer.quickshop.util.PlayerFinder
import org.maxgamer.quickshop.util.Util
import org.maxgamer.quickshop.util.logging.container.ShopRemoveLog
import java.util.UUID
import java.util.concurrent.atomic.AtomicBoolean
import java.util.logging.Level

/**
 * ChestShop core
 *
 * ブロック・インベントリ・看板・表示アイテムを扱うメソッドは、ショップの位置を所有するリージョンスレッドで呼ぶこと。
 * 等価性は同一インスタンスかどうかで判定する（可変な価格や在庫設定でハッシュが変わらないようにするため）。
 */
open class ContainerShop : Shop {
    private val plugin: QuickShop
    final override val location: Location
    private val extra: YamlConfiguration

    /**
     * WARNING: This UUID will changed after plugin reload, shop reload or server restart DO NOT USE
     * IT TO STORE DATA!
     */
    override val runtimeRandomUniqueId: UUID = UUID.randomUUID()

    // 以下の _ 付きフィールドは、副作用のある setter を通さずに読み書きするための実体
    @Volatile
    private var _moderator: ShopModerator
    private var _price: Double
    private var _shopType: ShopType
    private var unlimited: Boolean
    private var alwaysCountingContainer = false
    private var _item: ItemStack
    private var _currency: String?
    private var disableDisplay: Boolean
    private var _taxAccount: UUID?

    /**
     * Returns the display item associated with this shop.
     */
    var displayItem: AbstractDisplayItem? = null
        private set

    @Volatile
    private var loaded = false

    @Volatile
    private var deleted = false
    private val deleting = AtomicBoolean()

    @Volatile
    private var leftShop = false

    @Volatile
    private var createBackup = false
    private val backupInProgress = AtomicBoolean()

    /**
     * Returns the attached shop object if any, otherwise null.
     */
    @Volatile
    final override var attachedShop: ContainerShop? = null
        private set

    @Volatile
    private var displayItemChanged = false

    @Volatile
    private var dirty = false

    @Volatile
    private var updating = false

    private constructor(s: ContainerShop) {
        Util.ensureThread(false)
        plugin = s.plugin
        location = s.location.clone()
        extra = s.extra
        _moderator = s._moderator.clone()
        _price = s._price
        _shopType = s._shopType
        unlimited = s.unlimited
        _item = s._item.clone()
        _currency = s._currency
        disableDisplay = s.disableDisplay
        _taxAccount = s._taxAccount
        alwaysCountingContainer = s.alwaysCountingContainer
        loaded = s.loaded
        deleted = s.deleted
        createBackup = s.createBackup
        dirty = true
        initDisplayItem()
    }

    /**
     * Adds a new shop. You need call ShopManager#loadShop if you create from outside of
     * ShopLoader.
     *
     * @param location  The location of the chest block
     * @param price     The cost per item
     * @param item      The itemstack with the properties we want. This is .cloned, no need to worry
     * about references
     * @param moderator The modertators
     * @param type      The shop type
     * @param unlimited The unlimited
     * @param plugin    The plugin instance
     * @param extra     The extra data saved by addon
     */
    @Suppress("DEPRECATION")
    constructor(
        plugin: QuickShop,
        location: Location,
        price: Double,
        item: ItemStack,
        moderator: ShopModerator,
        unlimited: Boolean,
        type: ShopType,
        extra: YamlConfiguration,
        currency: String?,
        disableDisplay: Boolean,
        taxAccount: UUID?
    ) {
        Util.ensureThread(false)
        this.plugin = plugin
        this.location = location
        this._price = price
        this._moderator = moderator
        this._item = item.clone()
        if (!plugin.isAllowStack) this._item.amount = 1
        if (item.hasItemMeta()) {
            val meta = item.itemMeta
            if (meta != null && meta.hasDisplayName() && meta.displayName.matches(Regex("\\{.*}"))) {
                // https://hub.spigotmc.org/jira/browse/SPIGOT-5964
                meta.setDisplayName(meta.displayName)
                item.itemMeta = meta
                this._item.itemMeta = meta
            }
        }
        this._shopType = type
        this.unlimited = unlimited
        this.extra = extra
        this._currency = currency
        this.disableDisplay = disableDisplay
        this._taxAccount = taxAccount
        initDisplayItem()
        dirty = false
        updateShopData()
        alwaysCountingContainer = getExtra(plugin).getBoolean("is-always-counting-container", false)
    }

    private fun updateShopData() {
        val section = getExtra(plugin)
        val legacyCurrency = section.getString("currency")
        if (legacyCurrency != null) {
            _currency = legacyCurrency
            section.set("currency", null)
            Util.debugLog("Shop $this currency data upgrade successful.")
        }
        setDirty()
        update()
    }

    override var isDisableDisplay: Boolean
        get() = disableDisplay
        set(disabled) {
            disableDisplay = disabled
            setDirty()
            update()
            checkDisplay()
        }

    override var taxAccount: UUID?
        get() {
            val uuid = _taxAccount ?: (plugin.shopManager as SimpleShopManager).cacheTaxAccount?.uniqueId
            val event = ShopTaxAccountGettingEvent(this, uuid)
            event.callEvent()
            return event.taxAccount
        }
        set(taxAccount) {
            _taxAccount = taxAccount
            setDirty()
            update()
        }

    override val taxAccountActual: UUID?
        get() = _taxAccount

    private fun initDisplayItem() {
        Util.ensureThread(false)
        if (!plugin.isDisplayEnabled || disableDisplay) return
        displayItem = when (AbstractDisplayItem.getNowUsing()) {
            DisplayType.REALITEM -> RealDisplayItem(this)
            DisplayType.VIRTUALITEM -> VirtualDisplayItem(this)
            // 非対応の種類は AbstractDisplayItem#getNowUsing が警告を出す
            else -> if (AbstractDisplayItem.isNotSupportVirtualItem()) RealDisplayItem(this) else VirtualDisplayItem(this)
        }
    }

    /**
     * Add an item to shops chest.
     *
     * 入りきらない分は追加せず破棄する（ドロップして増殖させない）。
     *
     * @param item   The itemstack. The amount does not matter, just everything else
     * @param amount The amount to add to the shop.
     */
    override fun add(item: ItemStack, amount: Int) {
        Util.ensureThread(false)
        if (unlimited || amount <= 0) return
        val inventory = inventory ?: return
        val refill = item.clone()
        val maxStackSize = minOf(inventory.maxStackSize, Util.getItemMaxStackSize(refill.type))
        if (maxStackSize <= 0) return
        var remaining = amount
        while (remaining > 0) {
            val stackSize = minOf(remaining, maxStackSize)
            refill.amount = stackSize
            if (inventory.addItem(refill).isNotEmpty()) break
            remaining -= stackSize
        }
        setSignText()
    }

    override fun addStaff(player: UUID): Boolean {
        Util.ensureThread(false)
        setDirty()
        val result = moderator.addStaff(player)
        update()
        if (result) plugin.server.pluginManager.callEvent(ShopModeratorChangedEvent(this, moderator))
        return result
    }

    /**
     * Buys amount of item from Player p. Does NOT check our inventory, or balances
     *
     * 全量を移動できない場合はインベントリを元に戻して [IllegalStateException] を投げる。
     *
     * @param buyer          The player to buy from
     * @param buyerInventory The buyer's inventory
     * @param loc2Drop       The location to drop items if inventory are full
     * @param amount         The amount to buy
     */
    override fun buy(buyer: UUID, buyerInventory: Inventory, loc2Drop: Location, amount: Int) {
        Util.ensureThread(false)
        if (amount < 0) {
            sell(buyer, buyerInventory, loc2Drop, Math.negateExact(amount))
            return
        }
        if (amount == 0) return
        // 溢れ分を捨てないよう、全量移動できない場合は在庫を元に戻して失敗させる
        check(ShopInventoryTransfer.move(this, buyerInventory, amount, false, plugin.logger)) {
            "Could not move $amount units from $buyer into the shop at $location"
        }
        setSignText()
        attachedShop?.setSignText()
    }

    override fun checkDisplay() {
        Util.ensureThread(false)
        val display = displayItem
        if (!plugin.isDisplayEnabled || disableDisplay || !loaded || deleted) {
            if (display != null && display.isSpawned) display.remove()
            return
        }
        updateAttachedShop()
        if (leftShop) {
            display?.remove()
            attachedShop?.refresh()
            return
        }
        if (display == null) {
            Util.debugLog("Warning: DisplayItem is null, this shouldn't happened...")
            val traceElement = Thread.currentThread().stackTrace[2]
            Util.debugLog("Call from: ${traceElement.className}#${traceElement.methodName}%${traceElement.lineNumber}")
            return
        }
        if (!display.isSpawned) {
            display.spawn()
        } else if (display.checkDisplayNeedRegen()) {
            display.fixDisplayNeedRegen()
        } else if (display.checkDisplayIsMoved()) {
            // 再生成した場合は移動の確認を省く
            display.fixDisplayMoved()
        }
        display.removeDupe()
    }

    override fun clearStaffs() {
        setDirty()
        moderator.clearStaffs()
        plugin.server.pluginManager.callEvent(ShopModeratorChangedEvent(this, moderator))
        update()
    }

    override fun delStaff(player: UUID): Boolean {
        Util.ensureThread(false)
        setDirty()
        val result = moderator.delStaff(player)
        update()
        if (result) plugin.server.pluginManager.callEvent(ShopModeratorChangedEvent(this, moderator))
        return result
    }

    /**
     * Deletes the shop from the list of shops and queues it for database
     */
    override fun delete() {
        Util.ensureThread(false)
        delete(false)
    }

    /**
     * Deletes the shop from the list of shops and queues it for database deletion
     *
     * @param memoryOnly whether to delete from database
     */
    override fun delete(memoryOnly: Boolean) {
        delete(memoryOnly, plugin.config.getBoolean("shop.refund"))
    }

    /**
     * 削除処理本体。返金するかどうかは呼び出し側が一度だけ決める（Purger との二重返金を防ぐ）。
     * 削除済み・削除中の再入は何もしない。
     */
    internal fun delete(memoryOnly: Boolean, refund: Boolean) {
        Util.ensureThread(false)
        if (deleted || !deleting.compareAndSet(false, true)) return
        try {
            val neighbor = attachedShop
            setDirty()
            if (Util.fireCancellableEvent(ShopDeleteEvent(this, memoryOnly))) {
                Util.debugLog("Shop deletion was canceled because a plugin canceled it.")
                return
            }
            deleted = true
            if (loaded) onUnload()
            if (!memoryOnly) {
                visitSignPositions { position, shopPosition ->
                    val registered = plugin.shopManager.getShop(shopPosition, true)
                    if (registered == null || registered === this) {
                        readShopSign(position)?.block?.type = Material.AIR
                    }
                }
            }
            plugin.shopManager.removeShop(this)
            if (!memoryOnly) {
                plugin.databaseHelper.removeShop(this)
                if (refund) refundOnDeletion()
            }
            neighbor?.refresh()
        } finally {
            deleting.set(false)
        }
    }

    /**
     * ワールドが読み込まれていない間の削除。ブロック（看板）に触れずにメモリと DB から削除し、看板の撤去は
     * [PendingSignCleanup] でチャンクの読み込み時に行う。ショップのワールド名は登録表から取る。
     * 削除返金はワールドが無いと経済処理を呼べないため行わず、SEVERE で記録する。
     */
    internal fun deleteInUnloadedWorld(): Boolean {
        val manager = plugin.shopManager as SimpleShopManager
        val world = manager.registeredWorldOf(this) ?: return false
        if (deleted || !deleting.compareAndSet(false, true)) return false
        try {
            if (Util.fireCancellableEvent(ShopDeleteEvent(this, false))) return false
            deleted = true
            loaded = false
            val x = location.blockX
            val y = location.blockY
            val z = location.blockZ
            manager.removeFromUnloadedWorld(world, this)
            plugin.databaseHelper.removeShop(world, x, y, z)
            manager.pendingSignCleanup.add(world, x, y, z)
            if (plugin.config.getBoolean("shop.refund") && plugin.config.getDouble("shop.cost") != 0.0) {
                plugin.logger.severe("The shop at $world($x, $y, $z) was deleted while its world was unloaded; the deletion refund " +
                    "for $owner was not paid because the economy needs the world. Refund it by hand if required.")
            }
            return true
        } finally {
            deleting.set(false)
        }
    }

    private fun refundOnDeletion() {
        val cost = plugin.config.getDouble("shop.cost")
        if (cost == 0.0) return
        val economy = plugin.economy
        val world = location.world
        if (economy == null || world == null || !cost.isFinite() || cost < 0) {
            plugin.logger.warning("Cannot refund shop deletion at $location because the economy or fee is invalid.")
            return
        }
        val currency = this.currency
        val owner = this.owner
        // イベントを発火するので、ショップのスレッドで先に解決しておく
        val fundingAccount = if (plugin.config.getBoolean("shop.refund-from-tax-account-as-much-as-possible")) taxAccount else null
        val deletionLocation = location.clone()
        val position = deletionLocation.toString()
        val worldName = world.name
        val id = UUID.randomUUID()
        val journal = (plugin.shopManager as SimpleShopManager).tradeCoordinator.journal
        val economyIdentity = org.maxgamer.quickshop.economy.EconomyIdentity.of(economy)
        fun refundRecord(state: String, closed: Boolean = false, resolved: Boolean = false) = JsonObject().apply {
            addProperty("id", id.toString())
            addProperty("time", System.currentTimeMillis())
            addProperty("kind", "SHOP_DELETION_REFUND")
            economyIdentity?.let { add("economy", it.toJson()) }
            addProperty("settlement", state)
            addProperty("shopOwner", owner.toString())
            addProperty("world", worldName)
            addProperty("x", deletionLocation.blockX)
            addProperty("y", deletionLocation.blockY)
            addProperty("z", deletionLocation.blockZ)
            addProperty("currency", currency)
            addProperty("total", cost)
            addProperty("fundingAccount", fundingAccount?.toString())
            addProperty("closed", closed)
            addProperty("resolved", resolved)
        }
        // キューの実行権を得る前に返金額を保存する。無効化や障害で未実行になった返金も照合できる。
        journal.recordDurably(refundRecord("PAYMENT_PENDING")).whenComplete { _, journalFailure ->
            if (journalFailure != null) {
                plugin.logger.log(Level.SEVERE, "Could not journal deletion refund $id at $position (cost=$cost, owner=$owner).", journalFailure)
                return@whenComplete
            }
            val started = AtomicBoolean()
            plugin.economyDispatcher.submit(economy, "deletion refund $id") {
                check(plugin.economy === economy) { "Economy changed before refund $id" }
                started.set(true)
                refundOnEconomyQueue(economy, fundingAccount, owner, cost, world, currency, position)
            }.whenComplete { paid, failure ->
                val state = when {
                    paid == true -> "SUCCEEDED"
                    !started.get() -> "NOT_EXECUTED"
                    failure != null -> "UNKNOWN"
                    else -> "RECOVERY_REQUIRED"
                }
                journal.recordDurably(refundRecord(state, closed = true, resolved = paid == true))
                if (paid != true) {
                    plugin.logger.log(Level.SEVERE, "Deletion refund $id at $position requires review: $state (cost=$cost, owner=$owner).", failure)
                }
            }
        }
    }

    /** 経済キューのスレッドで呼ぶ。残高確認から引き落とし・入金までを他の経済処理と直列に行う */
    private fun refundOnEconomyQueue(
        economy: AbstractEconomy, fundingAccount: UUID?, owner: UUID, cost: Double, world: World, currency: String?, position: String
    ): Boolean {
        var fundingDebited = 0.0
        if (fundingAccount != null) {
            val balance = economy.getBalance(fundingAccount, world, currency)
            if (balance.isFinite() && balance > 0) {
                val funding = minOf(cost, balance)
                if (economy.withdraw(fundingAccount, funding, world, currency)) {
                    fundingDebited = funding
                } else {
                    plugin.logger.warning("Could not debit the refund funding account for shop at $position. The server will fund the refund.")
                }
            }
        }
        if (economy.deposit(owner, cost, world, currency)) return true
        if (fundingDebited > 0 && !economy.deposit(requireNotNull(fundingAccount), fundingDebited, world, currency)) {
            plugin.logger.severe("Could not restore refund funding for shop at $position")
        }
        return false
    }

    override fun isAttached(b: Block): Boolean {
        Util.ensureThread(false)
        val attached = Util.getAttached(b) ?: return false
        return attached.world == location.world && attached.x == location.blockX &&
            attached.y == location.blockY && attached.z == location.blockZ
    }

    /**
     * Returns true if the ItemStack matches what this shop is selling/buying
     *
     * @param item The ItemStack
     * @return True if the ItemStack is the same (Excludes amounts)
     */
    override fun matches(item: ItemStack): Boolean {
        val givenItem = item.clone().apply { amount = 1 }
        val shopItem = this.item.clone().apply { amount = 1 }
        return plugin.itemMatcher.matches(shopItem, givenItem)
    }

    override fun onClick() {
        Util.ensureThread(false)
        refresh()
        setSignText()
    }

    /**
     * The ItemStack type of this shop
     */
    val material: Material
        get() = item.type

    /**
     * Unload ContainerShop.
     */
    override fun onUnload() {
        Util.ensureThread(false)
        if (!loaded) {
            Util.debugLog("Dupe unload request, canceled.")
            return
        }
        displayItem?.remove()
        update()
        loaded = false
        plugin.shopManager.loadedShops.remove(this)
        plugin.server.pluginManager.callEvent(ShopUnloadEvent(this))
    }

    override fun ownerName(forceUsername: Boolean): String {
        var name = PlayerFinder.findNameByUUID(owner)
        if (name.isNullOrEmpty()) name = plugin.text().of("unknown-owner").forLocale()
        if (!forceUsername && unlimited) name = plugin.text().of("admin-shop").forLocale()
        val event = ShopOwnerNameGettingEvent(this, owner, name)
        event.callEvent()
        return event.name ?: name
    }

    override val isFreeShop: Boolean
        get() = _price == 0.0

    override var isAlwaysCountingContainer: Boolean
        get() = alwaysCountingContainer
        set(value) {
            alwaysCountingContainer = value
            getExtra(plugin).set("is-always-counting-container", value)
            setDirty()
            update()
        }

    override fun ownerName(): String = ownerName(false)

    /**
     * Removes an item from the shop.
     *
     * @param item   The itemstack. The amount does not matter, just everything else
     * @param amount The amount to remove from the shop.
     */
    override fun remove(item: ItemStack, amount: Int) {
        Util.ensureThread(false)
        if (unlimited) return
        val inventory = inventory ?: return
        val stack = item.clone()
        val itemMaxStackSize = Util.getItemMaxStackSize(stack.type)
        if (itemMaxStackSize <= 0) return
        var remains = amount
        while (remains > 0) {
            val stackSize = minOf(remains, itemMaxStackSize)
            stack.amount = stackSize
            // 取り切れなければそれ以上は存在しないので打ち切る
            if (inventory.removeItem(stack).isNotEmpty()) break
            remains -= stackSize
        }
        setSignText()
    }

    /**
     * Sells amount of item to Player p. Does NOT check our inventory, or balances
     *
     * @param seller          The seller
     * @param sellerInventory The seller's inventory
     * @param loc2Drop        Location to drop items if inventory are full
     * @param amount          The amount to sell
     */
    override fun sell(seller: UUID, sellerInventory: Inventory, loc2Drop: Location, amount: Int) {
        Util.ensureThread(false)
        if (amount < 0) {
            buy(seller, sellerInventory, loc2Drop, Math.negateExact(amount))
            return
        }
        var remaining = Math.multiplyExact(amount, item.amount)
        // プレイヤーのインベントリに入りきらず足元へ落とす分
        val floor = ArrayList<ItemStack>(5)
        val itemMaxStackSize = Util.getItemMaxStackSize(item.type)
        if (unlimited && !alwaysCountingContainer) {
            val stack = item.clone()
            while (remaining > 0) {
                val stackSize = minOf(remaining, itemMaxStackSize)
                stack.amount = stackSize
                floor.addAll(sellerInventory.addItem(stack.clone()).values)
                remaining -= stackSize
            }
        } else {
            val chestInventory = checkNotNull(inventory) { "Shop inventory is unavailable" }
            val chestContents = chestInventory.contents
            var slot = 0
            while (remaining > 0 && slot < chestContents.size) {
                val stack = chestContents[slot++]
                if (stack == null || stack.type == Material.AIR || !matches(stack)) continue
                val stackSize = minOf(remaining, stack.amount)
                val moved = stack.clone().apply { this.amount = stackSize }
                stack.amount -= stackSize
                floor.addAll(sellerInventory.addItem(moved).values)
                remaining -= stackSize
            }
            chestInventory.contents = chestContents
            setSignText()
            attachedShop?.setSignText()
        }
        val world = loc2Drop.world
        for (stack in floor) world.dropItem(loc2Drop, stack)
    }

    fun inventoryAvailable(): Boolean = when {
        unlimited && !alwaysCountingContainer -> true
        isSelling -> remainingStock > 0
        isBuying -> remainingSpace > 0
        else -> true
    }

    override fun getSignText(locale: String): List<ComponentPackage> {
        val remaining = if (isBuying) remainingSpace else if (isSelling) remainingStock else 0
        return getSignText(locale, remaining)
    }

    private fun getSignText(locale: String, shopRemaining: Int): List<ComponentPackage> {
        Util.ensureThread(false)
        val text = plugin.text()
        val lines = ArrayList<ComponentPackage>(4)
        // 1 行目
        val statusStringKey = if (shopRemaining != 0 || (!isBuying && !isSelling)) "signs.status-available" else "signs.status-unavailable"
        lines += ComponentPackage(*fromLegacyText(
            text.of("signs.header", ownerName(false), text.of(statusStringKey).forLocale(locale)).forLocale(locale)
        ))

        // 2 行目
        val tradingStringKey: String
        val noRemainingStringKey: String
        when (shopType) {
            ShopType.BUYING -> {
                tradingStringKey = if (isStackingShop) "signs.stack-buying" else "signs.buying"
                noRemainingStringKey = "signs.out-of-space"
            }
            ShopType.SELLING -> {
                tradingStringKey = if (isStackingShop) "signs.stack-selling" else "signs.selling"
                noRemainingStringKey = "signs.out-of-stock"
            }
            else -> {
                tradingStringKey = "MissingKey for shop type:$shopType"
                noRemainingStringKey = "MissingKey for shop type:$shopType"
            }
        }
        val line2 = when (shopRemaining) {
            -1 -> text.of(tradingStringKey, text.of("signs.unlimited").forLocale(locale)).forLocale(locale)
            0 -> text.of(noRemainingStringKey).forLocale(locale)
            else -> text.of(tradingStringKey, shopRemaining.toString()).forLocale(locale)
        }
        // TODO No-longer use SHOP_SIGN_PREFIX since we use modern storage method. Pending for deletion.
        lines += ComponentPackage(*BungeeQuickChat.BungeeComponentBuilder().appendLegacy(SHOP_SIGN_PREFIX, line2).create())

        // 3 行目
        val left = text.of("signs.item-left").forLocale()
        val right = text.of("signs.item-right").forLocale()
        val meta = if (item.hasItemMeta()) item.itemMeta else null
        if (plugin.config.getBoolean("shop.force-use-item-original-name") || meta == null || !meta.hasDisplayName()) {
            val itemName = Util.getItemCustomName(item)
            val name = if (itemName == null) Util.getTranslateComponentForItem(item) else fromLegacyText(itemName)
            lines += ComponentPackage(*BungeeQuickChat.BungeeComponentBuilder().appendLegacyAndItem(left, name, right).create())
        } else {
            lines += ComponentPackage(*BungeeQuickChat.BungeeComponentBuilder()
                .appendLegacy(left, Util.getItemStackName(item), right).create())
        }

        // 4 行目
        val formattedPrice = plugin.shopManager.format(price, this)
        val line4 = if (isStackingShop) {
            text.of("signs.stack-price", formattedPrice, item.amount.toString(), Util.getItemStackName(item)).forLocale()
        } else {
            text.of("signs.price", formattedPrice).forLocale()
        }
        lines += ComponentPackage(*BungeeQuickChat.BungeeComponentBuilder().appendLegacy(line4).create())
        return lines
    }

    /**
     * Changes all lines of text on a sign near the shop
     *
     * @param lines The array of lines to change. Index is line number.
     */
    override fun setSignText(lines: List<ComponentPackage>) {
        val serializer = GsonComponentSerializer.gson()
        val rendered = lines.take(4).map { serializer.deserialize(ComponentSerializer.toString(*it.components)) }
        val dyeColor = Util.getDyeColor()
        val glowing = plugin.config.getBoolean("shop.sign-glowing")
        visitSignPositions { position, shopPosition ->
            if (deleted || plugin.shopManager.getShop(shopPosition, true) !== this) return@visitSignPositions
            val sign = readShopSign(position) ?: return@visitSignPositions
            claimShopSign(sign)
            val front = sign.getSide(Side.FRONT)
            rendered.forEachIndexed(front::line)
            if (dyeColor != null) front.color = dyeColor
            front.isGlowingText = glowing
            if (sign.update(false)) plugin.server.pluginManager.callEvent(ShopSignUpdateEvent(this, sign))
        }
    }

    /**
     * Updates signs attached to the shop
     */
    override fun setSignText() {
        val shopPosition = location.clone()
        OwnerThreads.atLocation(plugin, shopPosition, {
            if (deleted || !Util.isLoaded(shopPosition)) return@atLocation
            val selling = isSelling
            withTradeCapacity(selling) { capacity ->
                OwnerThreads.atLocation(plugin, shopPosition, {
                    if (!deleted && Util.isLoaded(shopPosition) && isSelling == selling) {
                        setSignText(getSignText(MsgUtil.getDefaultGameLanguageCode(), capacity))
                    }
                }, {})
            }
        }, {})
    }

    /**
     * Updates the shop into the database.
     */
    override fun update() {
        Util.ensureThread(false)
        if (updating) return
        if (Util.fireCancellableEvent(ShopUpdateEvent(this))) {
            Util.debugLog("The Shop update action was canceled by a plugin.")
            return
        }
        updating = true
        try {
            plugin.databaseHelper.updateShop(
                SimpleShopModerator.serialize(moderator), item, if (unlimited) 1 else 0, shopType.toID(), price,
                location.blockX, location.blockY, location.blockZ, location.world.name,
                saveExtraToYaml(), currency, disableDisplay, _taxAccount?.toString()
            )
            dirty = false
        } catch (exception: Exception) {
            plugin.logger.log(Level.WARNING, "Could not update a shop in the database! Changes will revert after a reboot!", exception)
        } finally {
            updating = false
        }
    }

    private fun notifyDisplayItemChange() {
        displayItemChanged = true
        val attached = attachedShop
        if (attached != null && !attached.displayItemChanged) attached.notifyDisplayItemChange()
    }

    /**
     * @return The durability of the item
     */
    override val durability: Short
        get() = (_item.itemMeta as Damageable).damage.toShort()

    /**
     * @return Returns a dummy itemstack of the item this shop is selling.
     */
    override var item: ItemStack
        get() = _item
        set(item) {
            Util.ensureThread(false)
            if (Util.fireCancellableEvent(ShopItemChangeEvent(this, _item, item))) {
                Util.debugLog("A plugin cancelled the item change event.")
                return
            }
            _item = item
            notifyDisplayItemChange()
            update()
            refresh()
        }

    override fun refresh() {
        Util.ensureThread(false)
        displayItem?.remove()
        if (plugin.isDisplayEnabled && !disableDisplay) {
            // ダブルチェストの状態と隣のショップを更新する
            updateAttachedShop()
            if (displayItemChanged) {
                initDisplayItem()
                displayItemChanged = false
            }
            val attached = attachedShop
            if (attached != null && attached.displayItemChanged) attached.refresh()
            // 左側のショップは表示を出さない
            if (!leftShop) displayItem?.spawn()
        }
        setSignText()
    }

    /**
     * Load ContainerShop.
     */
    override fun onLoad() {
        Util.ensureThread(false)
        if (loaded) {
            Util.debugLog("Dupe load request, canceled.")
            return
        }
        val shopsInChunk = plugin.shopManager.getShops(location.chunk)
        check(shopsInChunk != null && shopsInChunk.containsValue(this)) { "Shop must register into ShopManager before loading." }
        if (Util.fireCancellableEvent(ShopLoadEvent(this))) return
        loaded = true
        plugin.shopManager.loadedShops.add(this)
        plugin.shopContainerWatcher.scheduleCheck(this)
        // 価格制限に合わない価格は補正する
        val priceRestriction = plugin.shopManager.priceLimiter.check(item, price)
        if (priceRestriction.status != PriceLimiterStatus.PASS && price != priceRestriction.priceShouldBe) {
            _price = priceRestriction.priceShouldBe
            update()
        }
        checkDisplay()
    }

    override var moderator: ShopModerator
        get() = _moderator
        set(shopModerator) {
            Util.ensureThread(false)
            setDirty()
            _moderator = shopModerator
            update()
            plugin.server.pluginManager.callEvent(ShopModeratorChangedEvent(this, _moderator))
        }

    /**
     * The owner of the shop. Setting it changes the owner of this shop to the given player.
     */
    override var owner: UUID
        get() = _moderator.owner
        set(owner) {
            Util.ensureThread(false)
            _moderator.owner = owner
            setSignText()
            update()
            plugin.server.pluginManager.callEvent(ShopModeratorChangedEvent(this, _moderator))
        }

    /**
     * The price per item this shop is selling. Setting it sets the price of the shop.
     */
    override var price: Double
        get() = _price
        set(price) {
            Util.ensureThread(false)
            require(price.isFinite() && price >= 0) { "Shop price must be finite and non-negative" }
            if (Util.fireCancellableEvent(ShopPriceChangeEvent(this, _price, price))) {
                Util.debugLog("A plugin cancelled the price change event.")
                return
            }
            setDirty()
            _price = price
            setSignText()
            update()
        }

    /**
     * Returns the number of free spots in the chest for the particular item.
     *
     * @return remaining space
     */
    override val remainingSpace: Int
        get() {
            Util.ensureThread(false)
            if (unlimited && !alwaysCountingContainer) return -1
            return countTradeCapacity(false, inventory)
        }

    /**
     * Returns the number of items this shop has in stock.
     *
     * @return The number of items available for purchase.
     */
    override val remainingStock: Int
        get() {
            Util.ensureThread(false)
            if (unlimited && !alwaysCountingContainer) return -1
            return countTradeCapacity(true, inventory)
        }

    /** ショップ座標を所有するスレッドから呼ぶ。容量の読み出しは実際のインベントリの所有者に移す。 */
    internal fun withTradeCapacity(selling: Boolean, accept: (Int) -> Unit) {
        if (unlimited && !alwaysCountingContainer) {
            accept(-1)
        } else {
            withTradeInventory({ accept(countTradeCapacity(selling, it)) }, { accept(0) })
        }
    }

    private fun countTradeCapacity(selling: Boolean, source: Inventory?): Int {
        val capacity = if (selling) Util.countItems(source, this) else Util.countSpace(source, this)
        ShopInventoryCalculateEvent(this, if (selling) -1 else capacity, if (selling) capacity else -1).callEvent()
        return capacity
    }

    /**
     * The shop type. Setting it changes a shop type to Buying or Selling and updates the signs nearby.
     */
    override var shopType: ShopType
        get() = _shopType
        set(newShopType) {
            Util.ensureThread(false)
            if (_shopType == newShopType) return
            setDirty()
            if (Util.fireCancellableEvent(ShopTypeChangeEvent(this, _shopType, newShopType))) {
                Util.debugLog("Some addon cancelled shop type changes, target shop: $this")
                return
            }
            _shopType = newShopType
            setSignText()
            update()
        }

    /**
     * Returns a list of signs that are attached to this shop (QuickShop and blank signs only)
     *
     * @return a list of signs that are attached to this shop (QuickShop and blank signs only)
     */
    override val signs: List<Sign>
        get() {
            Util.ensureThread(false)
            if (!location.isWorldLoaded) return emptyList()
            return signPositions(location).mapNotNull { position ->
                if (!Bukkit.isOwnedByCurrentRegion(position)) return@mapNotNull null
                readShopSign(position)?.also(::claimShopSign)
            }
        }

    private fun signPositions(shopPosition: Location): List<Location> = SIGN_FACES.map { face ->
        shopPosition.clone().add(face.modX.toDouble(), 0.0, face.modZ.toDouble())
    }

    private fun visitSignPositions(action: (Location, Location) -> Unit) {
        val shopPosition = location.clone()
        if (!shopPosition.isWorldLoaded) return
        for (position in signPositions(shopPosition)) {
            OwnerThreads.atLocation(plugin, position, { action(position, shopPosition) }, {})
        }
    }

    private fun readShopSign(position: Location): Sign? {
        if (!Util.isLoaded(position)) return null
        val block = position.block
        if (!isAttached(block)) return null
        val sign = block.getState(false) as? Sign ?: return null
        return sign.takeIf(::isShopSign)
    }

    private fun saveToShopSignStorage(): ShopSignStorage =
        ShopSignStorage(location.world.name, location.blockX, location.blockY, location.blockZ)

    override fun claimShopSign(sign: Sign) {
        sign.persistentDataContainer.set(Shop.SHOP_NAMESPACED_KEY, ShopSignPersistentDataType.INSTANCE, saveToShopSignStorage())
    }

    /**
     * @return The list of players who can manage the shop.
     */
    // 外部からは addStaff 等で変更させるため複製を返す
    override val staffs: List<UUID>
        get() = ArrayList(_moderator.staffs)

    override val isBuying: Boolean
        get() = _shopType == ShopType.BUYING

    override val isLoaded: Boolean
        get() = loaded

    override val isSelling: Boolean
        get() = _shopType == ShopType.SELLING

    override var isUnlimited: Boolean
        get() = unlimited
        set(unlimited) {
            Util.ensureThread(false)
            this.unlimited = unlimited
            setSignText()
            update()
        }

    /**
     * Check shop is or not still Valid.
     *
     * @return isValid
     */
    override val isValid: Boolean
        get() {
            Util.ensureThread(false)
            return !deleted && Util.canBeShop(location.block)
        }

    override val isDeleted: Boolean
        get() = deleted

    override val display: AbstractDisplayItem?
        get() = displayItem

    override fun setDirty() {
        dirty = true
    }

    override var isDirty: Boolean
        get() = dirty
        set(isDirty) {
            dirty = isDirty
        }

    /**
     * Returns a clone of this shop. References to the same display item, itemstack, location and
     * owner as this shop does. Do not modify them or you will modify this shop.
     *
     * **NOT A DEEP CLONE**
     */
    @Suppress("MethodDoesntCallSuperMethod")
    public override fun clone(): ContainerShop = ContainerShop(this)

    override fun toString(): String =
        "Shop ${location.world?.name ?: "unloaded world"}(${location.blockX}, ${location.blockY}, ${location.blockZ})" +
            " Owner: ${ownerName(false)} - $owner, Unlimited: $unlimited Price: $_price"

    /**
     * The enchantments the shop has on its items.
     */
    val enchants: Map<Enchantment, Int>
        get() = item.itemMeta?.takeIf { it.hasEnchants() }?.enchants ?: emptyMap()

    /**
     * The chest this shop is based on.
     *
     * 呼び出すたびにブロックステートを取り直し [ShopInventoryEvent] を発火する。取引中は一度だけ取得して使い回すこと。
     * コンテナが失われていればショップを削除して null を返す。
     */
    val inventory: Inventory?
        get() {
            Util.ensureThread(false)
            val state = location.block.getState(false)
            var inv: Inventory? = null
            if (state.type == Material.ENDER_CHEST) {
                // エンダーチェストは所有者の在庫。見つからない（オフライン・別スレッド・OpenInv 無し）場合は
                // 取引できないだけで、無効なコンテナとして削除しない
                val online = Bukkit.getPlayer(owner)?.takeIf { it.isOnline }
                inv = when {
                    // オンライン本人の公開 EnderChest API は、そのプレイヤーを所有するスレッドでのみ呼ぶ
                    online != null -> if (!Util.isFolia() || Bukkit.isOwnedByCurrentRegion(online)) online.enderChest else null
                    // Folia ではオフラインのプレイヤーデータを安全に読み書きする公開 API が無い
                    Util.isFolia() -> null
                    else -> offlineEnderChest()
                } ?: return null
            }
            if (inv == null) {
                val holder = state as? InventoryHolder
                if (holder == null) {
                    removeInvalidContainer()
                    return null
                }
                inv = holder.inventory
            }
            return publishInventory(inv)
        }

    /** ブロック側でインベントリの種類を確かめてから、エンダーチェストなら所有者の EntityScheduler へ移す。 */
    internal fun withTradeInventory(accept: (Inventory) -> Unit, unavailable: () -> Unit) {
        check(Bukkit.isOwnedByCurrentRegion(location))
        if (Util.isFolia() && location.block.type == Material.ENDER_CHEST) {
            val account = owner
            OwnerThreads.forPlayer(plugin, account, { player ->
                if (player.isOnline && !deleted && owner == account) accept(publishInventory(player.enderChest))
                else unavailable()
            }, { withOfflineEnderChestOnFolia(account, accept, unavailable) })
        } else {
            val inventory = inventory ?: return unavailable()
            accept(inventory)
            if (location.block.type == Material.ENDER_CHEST) saveOfflineEnderChest()
        }
    }

    /**
     * Folia でオフライン所有者のエンダーチェストを扱う。OpenInv（Folia 対応を宣言する版）は、ティックスレッド以外からの
     * オフラインプレイヤーの読み込みをグローバルリージョンで実行する。同じ実行場所で、所有者ごとに同時に 1 件だけ、
     * 読み込み → 変更 → 保存（Player#saveData）を一つのタスクで行う。実行時に所有者がオンラインになっていれば扱わない
     * （呼び出し側がオンラインの経路で再試行できるよう unavailable を返す）。
     *
     * QuickShop の排他は OpenInv 自身や他プラグインの同時アクセスまでは止められない。所有者のログイン処理と
     * 保存が重なった場合の結果は OpenInv と Folia の処理順に依存する（文書に記録）。
     */
    private fun withOfflineEnderChestOnFolia(account: UUID, accept: (Inventory) -> Unit, unavailable: () -> Unit) {
        val openInvPlugin = plugin.openInvPlugin
        // Folia は folia-supported を宣言しないプラグインを読み込まないので、有効な OpenInv は Folia 対応版である
        if (openInvPlugin == null || !openInvPlugin.isEnabled || openInvApi() == null) {
            unavailable()
            return
        }
        if (!OFFLINE_ENDER_CHEST_IN_USE.add(account)) {
            unavailable()
            return
        }
        val release = { OFFLINE_ENDER_CHEST_IN_USE.remove(account) }
        try {
            Bukkit.getGlobalRegionScheduler().execute(plugin) {
                try {
                    if (!plugin.isEnabled || deleted || owner != account || Bukkit.getPlayer(account)?.isOnline == true) {
                        unavailable()
                        return@execute
                    }
                    val inventory = offlineEnderChest()
                    if (inventory == null) {
                        unavailable()
                        return@execute
                    }
                    accept(publishInventory(inventory))
                    saveOfflineEnderChest()
                } catch (failure: RuntimeException) {
                    plugin.logger.log(Level.SEVERE, "Offline ender chest access failed for $account at $location.", failure)
                    unavailable()
                } finally {
                    release()
                }
            }
        } catch (failure: RuntimeException) {
            release()
            unavailable()
        }
    }

    /** OpenInv が導入されていない場合は、その API クラスに触れずに null を返す */
    private fun openInvApi(): IOpenInv? {
        val openInvPlugin = plugin.openInvPlugin ?: return null
        return try {
            openInvPlugin as? IOpenInv
        } catch (_: LinkageError) {
            null
        }
    }

    /** Paper でオフライン所有者のエンダーチェストを OpenInv の公開 API で読み込む */
    private fun offlineEnderChest(): Inventory? {
        val openInv = openInvApi() ?: return null
        return try {
            val offlinePlayer = PlayerFinder.findOfflinePlayerByUUID(owner)
            val player = openInv.loadPlayer(offlinePlayer) ?: return null
            openInv.getSpecialEnderChest(player, false).bukkitInventory
        } catch (exception: Exception) {
            Util.debugLog(exception.message.orEmpty())
            null
        }
    }

    /**
     * オフライン所有者のエンダーチェストを変更した直後に、Bukkit の公開 API でプレイヤーデータを保存する。
     * OpenInv は読み込んだプレイヤーをキャッシュが外れるときにしか保存しないため、その前に停止すると変更が失われる。
     * 保存できなかった場合も OpenInv のキャッシュには変更が残るが、異常終了時の保存は保証できないので SEVERE で残す。
     */
    private fun saveOfflineEnderChest() {
        if (Bukkit.getPlayer(owner)?.isOnline == true) return
        val openInv = openInvApi() ?: return
        try {
            val player = openInv.loadPlayer(PlayerFinder.findOfflinePlayerByUUID(owner)) ?: return
            if (!player.isOnline) player.saveData()
        } catch (failure: Exception) {
            plugin.logger.log(Level.SEVERE, "Could not save the offline ender chest of $owner after a trade at $location; " +
                "the change stays in OpenInv's cache but may be lost if the server stops abnormally.", failure)
        }
    }

    private fun publishInventory(source: Inventory): Inventory {
        val event = ShopInventoryEvent(this, source)
        event.callEvent()
        return event.inventory
    }

    private fun removeInvalidContainer() {
        if (createBackup) {
            delete(true)
            return
        }
        if (!plugin.isEnabled || !backupInProgress.compareAndSet(false, true)) return
        val position = location.clone()
        try {
            Bukkit.getAsyncScheduler().runNow(plugin) {
                val saved = Util.backupDatabase()
                OwnerThreads.atLocation(plugin, position, {
                    backupInProgress.set(false)
                    if (!saved || deleted || !Util.isLoaded(position) ||
                        plugin.shopManager.getShop(position, true) !== this || Util.canBeShop(position.block)) return@atLocation
                    createBackup = true
                    plugin.logEvent(ShopRemoveLog(Util.getNilUniqueId(), "Inventory Invalid", saveToInfoStorage()))
                    delete(false)
                }, { backupInProgress.set(false) })
            }
        } catch (failure: RuntimeException) {
            backupInProgress.set(false)
            plugin.logger.log(Level.WARNING, "Could not schedule a database backup for the invalid shop at $position.", failure)
        }
    }

    /**
     * Returns true if this shop is a double chest, and the other half is selling/buying the same as
     * this is buying/selling.
     */
    val isDoubleShop: Boolean
        get() {
            Util.ensureThread(false)
            val attached = attachedShop ?: return false
            // 同じ商品で売りと買いが分かれている場合だけダブルショップ
            return attached.matches(_item) && _shopType != attached.shopType
        }

    /**
     * Updates the attachedShop variable to reflect the currently attached shop, if any.
     * Also updates the left shop status.
     */
    override fun updateAttachedShop() {
        // TODO: Rewrite centering item feature, currently implement is buggy and mess
        Util.ensureThread(false)
        val attachedChest = Util.getSecondHalf(location.block)
        val previous = attachedShop
        // 連鎖的なチャンク読み込みを避ける
        val attached = if (attachedChest == null || !Util.isLoaded(attachedChest.location)) {
            null
        } else {
            plugin.shopManager.getShop(attachedChest.location) as ContainerShop?
        }
        attachedShop = attached
        if (attached != null && attached.matches(item)) {
            updateLeftShop()
        } else {
            leftShop = false
        }
        if (attached != previous) notifyDisplayItemChange()
    }

    /**
     * This function calculates which block of a double chest is the left block,
     * relative to the direction the chest is facing. Left shops don't spawn items since
     * they merge items with the right shop.
     * It also updates the isLeftShop status of this class to reflect the changes.
     */
    private fun updateLeftShop() {
        // TODO: Rewrite centering item feature, currently implement is buggy and mess
        val attached = attachedShop ?: return
        val previous = leftShop
        val other = attached.location
        leftShop = when ((location.block.blockData as Chest).facing) {
            // 西向きは z が小さい方が左
            BlockFace.WEST -> location.z < other.z
            BlockFace.EAST -> location.z > other.z
            BlockFace.NORTH -> location.x > other.x
            BlockFace.SOUTH -> location.x < other.x
            else -> false
        }
        if (leftShop != previous) notifyDisplayItemChange()
    }

    /**
     * Checks to see if it is a real double without updating anything.
     *
     * @return If the chest is a real double chest, as in it is a double and it has the same item.
     */
    override val isRealDouble: Boolean
        get() {
            Util.ensureThread(false)
            return attachedShop?.matches(_item) == true
        }

    override val isLeftShop: Boolean
        get() = leftShop

    /**
     * Check the container still there and we can keep use it.
     */
    fun checkContainer() {
        Util.ensureThread(false)
        if (!loaded || !Util.isLoaded(location)) return
        if (!Util.canBeShop(location.block)) {
            Util.debugLog("Shop at $location@${location.block} container was missing, deleting...")
            plugin.logEvent(ShopRemoveLog(Util.getNilUniqueId(), "Container invalid", saveToInfoStorage()))
            onUnload()
            delete(false)
        }
    }

    override fun saveExtraToYaml(): String = extra.saveToString()

    /**
     * Gets the plugin's k-v map to storage the data. It is spilt by plugin name, different name
     * have different map, the data won't conflict. But if you plugin name is too common, add a
     * prefix will be a good idea.
     *
     * @param plugin Plugin instance
     * @return The data table
     */
    override fun getExtra(plugin: Plugin): ConfigurationSection =
        extra.getConfigurationSection(plugin.name) ?: extra.createSection(plugin.name)

    /**
     * Save the extra data to the shop.
     *
     * @param plugin Plugin instace
     * @param data   The data table
     */
    override fun setExtra(plugin: Plugin, data: ConfigurationSection) {
        extra.set(plugin.name, data)
        setDirty()
        update()
    }

    /**
     * Gets shop status is stacking shop
     *
     * 実行中に設定が変わってもショップ側は追従しないため、作成時に確定したアイテム数だけで判定する。
     *
     * @return The shop stacking status
     */
    override val isStackingShop: Boolean
        get() = _item.amount > 1

    /**
     * The currency that shop use; null to use default currency
     */
    override var currency: String?
        get() = _currency
        set(currency) {
            _currency = currency
            setDirty()
            update()
        }

    override fun openPreview(player: Player) {
        Util.ensureThread(false)
        if (player.isSleeping) return
        val preview = item.clone()
        if (Util.fireCancellableEvent(ShopInventoryPreviewEvent(player, preview))) {
            Util.debugLog("Inventory preview was canceled by a plugin.")
            return
        }
        plugin.shopInventory.openPreview(player, preview)
    }

    override fun saveToInfoStorage(): ShopInfoStorage = ShopInfoStorage(
        location.world.name, BlockPosition.of(location), SimpleShopModerator.serialize(moderator), price,
        Util.serialize(item), if (unlimited) 1 else 0, shopType.toID(), saveExtraToYaml(), currency,
        disableDisplay, taxAccount
    )

    private companion object {
        /** Folia でオフライン所有者のエンダーチェストを扱っている所有者（同じ所有者への同時アクセスを防ぐ） */
        val OFFLINE_ENDER_CHEST_IN_USE: MutableSet<UUID> = java.util.concurrent.ConcurrentHashMap.newKeySet()
        // 旧形式の看板判定用。現在は PersistentDataContainer で識別する
        private const val SHOP_SIGN_PREFIX = "§d§o §r"
        private val SIGN_FACES = arrayOf(BlockFace.EAST, BlockFace.NORTH, BlockFace.SOUTH, BlockFace.WEST)
    }
}
