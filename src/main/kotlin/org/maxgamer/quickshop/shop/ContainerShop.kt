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

import com.lishid.openinv.IOpenInv
import net.kyori.adventure.text.serializer.gson.GsonComponentSerializer
import net.md_5.bungee.chat.ComponentSerializer
import org.bukkit.Location
import org.bukkit.Material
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
import org.maxgamer.quickshop.api.event.ShopDeleteEvent
import org.maxgamer.quickshop.api.event.ShopInventoryCalculateEvent
import org.maxgamer.quickshop.api.event.ShopInventoryEvent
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
import org.maxgamer.quickshop.chat.platform.minedown.BungeeQuickChat.fromLegacyText
import org.maxgamer.quickshop.economy.EconomyLock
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
    private val location: Location
    private val extra: YamlConfiguration
    private val runtimeRandomUniqueId: UUID = UUID.randomUUID()
    private var moderator: ShopModerator
    private var price: Double
    private var shopType: ShopType
    private var unlimited: Boolean
    private var alwaysCountingContainer = false
    private var item: ItemStack
    private var currency: String?
    private var disableDisplay: Boolean
    private var taxAccount: UUID?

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
    private var inventoryPreview: InventoryPreview? = null

    @Volatile
    private var attachedShop: ContainerShop? = null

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
        moderator = s.moderator.clone()
        price = s.price
        shopType = s.shopType
        unlimited = s.unlimited
        item = s.item.clone()
        currency = s.currency
        disableDisplay = s.disableDisplay
        taxAccount = s.taxAccount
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
        this.price = price
        this.moderator = moderator
        this.item = item.clone()
        if (!plugin.isAllowStack) this.item.amount = 1
        if (item.hasItemMeta()) {
            val meta = item.itemMeta
            if (meta != null && meta.hasDisplayName() && meta.displayName.matches(Regex("\\{.*}"))) {
                // https://hub.spigotmc.org/jira/browse/SPIGOT-5964
                meta.setDisplayName(meta.displayName)
                item.itemMeta = meta
                this.item.itemMeta = meta
            }
        }
        this.shopType = type
        this.unlimited = unlimited
        this.extra = extra
        this.currency = currency
        this.disableDisplay = disableDisplay
        this.taxAccount = taxAccount
        initDisplayItem()
        dirty = false
        updateShopData()
        alwaysCountingContainer = getExtra(plugin).getBoolean("is-always-counting-container", false)
    }

    private fun updateShopData() {
        val section = getExtra(plugin)
        val legacyCurrency = section.getString("currency")
        if (legacyCurrency != null) {
            currency = legacyCurrency
            section.set("currency", null)
            Util.debugLog("Shop $this currency data upgrade successful.")
        }
        setDirty()
        update()
    }

    override fun isDisableDisplay(): Boolean = disableDisplay

    override fun setDisableDisplay(disabled: Boolean) {
        disableDisplay = disabled
        setDirty()
        update()
        checkDisplay()
    }

    override fun getTaxAccount(): UUID? {
        val uuid = taxAccount ?: (plugin.shopManager as SimpleShopManager).cacheTaxAccount?.uniqueId
        val event = ShopTaxAccountGettingEvent(this, uuid)
        event.callEvent()
        return event.taxAccount
    }

    override fun setTaxAccount(taxAccount: UUID?) {
        this.taxAccount = taxAccount
        setDirty()
        update()
    }

    override fun getTaxAccountActual(): UUID? = taxAccount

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
                for (sign in getSigns()) sign.block.type = Material.AIR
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

    private fun refundOnDeletion() {
        val cost = plugin.config.getDouble("shop.cost")
        if (cost == 0.0) return
        val economy = plugin.economy
        val world = location.world
        if (economy == null || world == null || !cost.isFinite() || cost < 0) {
            plugin.logger.warning("Cannot refund shop deletion at $location because the economy or fee is invalid.")
            return
        }
        val currency = getCurrency()
        val owner = getOwner()
        // イベントを発火するのでロックの外で解決する
        val fundingAccount = if (plugin.config.getBoolean("shop.refund-from-tax-account-as-much-as-possible")) getTaxAccount() else null
        // 残高確認から引き落とし・入金までを他の取引と直列化する
        val completed: Boolean? = EconomyLock.withLock({
            var fundingDebited = 0.0
            try {
                if (fundingAccount != null) {
                    val balance = economy.getBalance(fundingAccount, world, currency)
                    if (balance.isFinite() && balance > 0) {
                        val funding = minOf(cost, balance)
                        if (economy.withdraw(fundingAccount, funding, world, currency)) {
                            fundingDebited = funding
                        } else {
                            plugin.logger.warning("Could not debit the refund funding account for shop at $location. The server will fund the refund.")
                        }
                    }
                }
                if (economy.deposit(owner, cost, world, currency)) return@withLock true
                plugin.logger.warning("The economy rejected the deletion refund for shop at $location")
            } catch (failure: RuntimeException) {
                plugin.logger.log(Level.WARNING, "Deletion refund failed for shop at $location", failure)
            }
            if (fundingDebited > 0) {
                try {
                    if (!economy.deposit(fundingAccount!!, fundingDebited, world, currency)) {
                        plugin.logger.severe("Could not restore refund funding for shop at $location")
                    }
                } catch (failure: RuntimeException) {
                    plugin.logger.log(Level.SEVERE, "Could not restore refund funding for shop at $location", failure)
                }
            }
            false
        }, { null })
        if (completed == null) {
            plugin.logger.warning("Timed out waiting for the economy; the deletion refund for shop at $location was not paid.")
        }
    }

    override fun isAttached(b: Block): Boolean {
        Util.ensureThread(false)
        return location.block == Util.getAttached(b)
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
        inventoryPreview?.close()
        displayItem?.remove()
        update()
        loaded = false
        plugin.shopManager.loadedShops.remove(this)
        plugin.server.pluginManager.callEvent(ShopUnloadEvent(this))
    }

    override fun ownerName(forceUsername: Boolean): String {
        var name = PlayerFinder.findNameByUUID(getOwner())
        if (name.isNullOrEmpty()) name = plugin.text().of("unknown-owner").forLocale()
        if (!forceUsername && unlimited) name = plugin.text().of("admin-shop").forLocale()
        val event = ShopOwnerNameGettingEvent(this, getOwner(), name)
        event.callEvent()
        return event.name ?: name
    }

    override fun isFreeShop(): Boolean = price == 0.0

    override fun isAlwaysCountingContainer(): Boolean = alwaysCountingContainer

    override fun setAlwaysCountingContainer(value: Boolean) {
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
        isSelling() -> getRemainingStock() > 0
        isBuying() -> getRemainingSpace() > 0
        else -> true
    }

    override fun getSignText(locale: String): List<ComponentPackage> {
        Util.ensureThread(false)
        val text = plugin.text()
        val lines = ArrayList<ComponentPackage>(4)
        // 1 行目
        val statusStringKey = if (inventoryAvailable()) "signs.status-available" else "signs.status-unavailable"
        lines += ComponentPackage(*fromLegacyText(
            text.of("signs.header", ownerName(false), text.of(statusStringKey).forLocale(locale)).forLocale(locale)
        ))

        // 2 行目
        val shopRemaining: Int
        val tradingStringKey: String
        val noRemainingStringKey: String
        when (shopType) {
            ShopType.BUYING -> {
                shopRemaining = getRemainingSpace()
                tradingStringKey = if (isStackingShop()) "signs.stack-buying" else "signs.buying"
                noRemainingStringKey = "signs.out-of-space"
            }
            ShopType.SELLING -> {
                shopRemaining = getRemainingStock()
                tradingStringKey = if (isStackingShop()) "signs.stack-selling" else "signs.selling"
                noRemainingStringKey = "signs.out-of-stock"
            }
            else -> {
                shopRemaining = 0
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
        val line4 = if (isStackingShop()) {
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
        Util.ensureThread(false)
        val serializer = GsonComponentSerializer.gson()
        val dyeColor = Util.getDyeColor()
        val glowing = plugin.config.getBoolean("shop.sign-glowing")
        for (sign in getSigns()) {
            val front = sign.getSide(Side.FRONT)
            for (i in 0 until minOf(lines.size, 4)) {
                front.line(i, serializer.deserialize(ComponentSerializer.toString(*lines[i].components)))
            }
            if (dyeColor != null) front.color = dyeColor
            front.isGlowingText = glowing
            sign.update(true)
            plugin.server.pluginManager.callEvent(ShopSignUpdateEvent(this, sign))
        }
    }

    /**
     * Updates signs attached to the shop
     */
    override fun setSignText() {
        Util.ensureThread(false)
        if (!Util.isLoaded(location)) return
        setSignText(getSignText(MsgUtil.getDefaultGameLanguageCode()))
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
                saveExtraToYaml(), currency, disableDisplay, taxAccount?.toString()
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
    override fun getDurability(): Short = (item.itemMeta as Damageable).damage.toShort()

    /**
     * @return Returns a dummy itemstack of the item this shop is selling.
     */
    override fun getItem(): ItemStack = item

    override fun setItem(item: ItemStack) {
        Util.ensureThread(false)
        if (Util.fireCancellableEvent(ShopItemChangeEvent(this, this.item, item))) {
            Util.debugLog("A plugin cancelled the item change event.")
            return
        }
        this.item = item
        notifyDisplayItemChange()
        update()
        refresh()
    }

    override fun refresh() {
        Util.ensureThread(false)
        inventoryPreview?.close()
        inventoryPreview = null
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
            price = priceRestriction.priceShouldBe
            update()
        }
        checkDisplay()
    }

    /**
     * @return The location of the shops chest
     */
    override fun getLocation(): Location = location

    override fun getModerator(): ShopModerator = moderator

    override fun setModerator(shopModerator: ShopModerator) {
        Util.ensureThread(false)
        setDirty()
        moderator = shopModerator
        update()
        plugin.server.pluginManager.callEvent(ShopModeratorChangedEvent(this, moderator))
    }

    /**
     * @return The name of the player who owns the shop.
     */
    override fun getOwner(): UUID = moderator.owner

    /**
     * Changes the owner of this shop to the given player.
     *
     * @param owner the new owner
     */
    override fun setOwner(owner: UUID) {
        Util.ensureThread(false)
        moderator.owner = owner
        setSignText()
        update()
        plugin.server.pluginManager.callEvent(ShopModeratorChangedEvent(this, moderator))
    }

    /**
     * @return The price per item this shop is selling
     */
    override fun getPrice(): Double = price

    /**
     * Sets the price of the shop.
     *
     * @param price The new price of the shop.
     */
    override fun setPrice(price: Double) {
        Util.ensureThread(false)
        require(price.isFinite() && price >= 0) { "Shop price must be finite and non-negative" }
        if (Util.fireCancellableEvent(ShopPriceChangeEvent(this, this.price, price))) {
            Util.debugLog("A plugin cancelled the price change event.")
            return
        }
        setDirty()
        this.price = price
        setSignText()
        update()
    }

    /**
     * Returns the number of free spots in the chest for the particular item.
     *
     * @return remaining space
     */
    override fun getRemainingSpace(): Int {
        Util.ensureThread(false)
        if (unlimited && !alwaysCountingContainer) return -1
        val space = Util.countSpace(inventory, this)
        ShopInventoryCalculateEvent(this, space, -1).callEvent()
        return space
    }

    /**
     * Returns the number of items this shop has in stock.
     *
     * @return The number of items available for purchase.
     */
    override fun getRemainingStock(): Int {
        Util.ensureThread(false)
        if (unlimited && !alwaysCountingContainer) return -1
        val stock = Util.countItems(inventory, this)
        ShopInventoryCalculateEvent(this, -1, stock).callEvent()
        return stock
    }

    override fun getShopType(): ShopType = shopType

    /**
     * Changes a shop type to Buying or Selling. Also updates the signs nearby.
     *
     * @param newShopType The new type (ShopType.BUYING or ShopType.SELLING)
     */
    override fun setShopType(newShopType: ShopType) {
        Util.ensureThread(false)
        if (shopType == newShopType) return
        setDirty()
        if (Util.fireCancellableEvent(ShopTypeChangeEvent(this, shopType, newShopType))) {
            Util.debugLog("Some addon cancelled shop type changes, target shop: $this")
            return
        }
        shopType = newShopType
        setSignText()
        update()
    }

    /**
     * Returns a list of signs that are attached to this shop (QuickShop and blank signs only)
     *
     * @return a list of signs that are attached to this shop (QuickShop and blank signs only)
     */
    override fun getSigns(): List<Sign> {
        Util.ensureThread(false)
        if (location.world == null) return emptyList()
        val block = location.block
        val signs = ArrayList<Sign>(4)
        for (face in SIGN_FACES) {
            val sign = block.getRelative(face).getState(false) as? Sign ?: continue
            if (isShopSign(sign)) {
                claimShopSign(sign)
                signs += sign
            }
        }
        return signs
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
    override fun getStaffs(): List<UUID> = ArrayList(moderator.staffs)

    override fun isBuying(): Boolean = shopType == ShopType.BUYING

    override fun isLoaded(): Boolean = loaded

    override fun isSelling(): Boolean = shopType == ShopType.SELLING

    override fun isUnlimited(): Boolean = unlimited

    override fun setUnlimited(unlimited: Boolean) {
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
    override fun isValid(): Boolean {
        Util.ensureThread(false)
        return !deleted && Util.canBeShop(location.block)
    }

    override fun isDeleted(): Boolean = deleted

    override fun getDisplay(): AbstractDisplayItem? = displayItem

    override fun setDirty() {
        dirty = true
    }

    override fun isDirty(): Boolean = dirty

    override fun setDirty(isDirty: Boolean) {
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
            " Owner: ${ownerName(false)} - ${getOwner()}, Unlimited: $unlimited Price: $price"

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
            val openInvPlugin = plugin.openInvPlugin
            if (state.type == Material.ENDER_CHEST && openInvPlugin != null) {
                try {
                    val offlinePlayer = PlayerFinder.findOfflinePlayerByUUID(getOwner())
                    val openInv = openInvPlugin as IOpenInv
                    val player = openInv.loadPlayer(offlinePlayer)
                    if (player != null) {
                        inv = openInv.getSpecialEnderChest(player, offlinePlayer.isOnline).bukkitInventory
                    }
                } catch (exception: Exception) {
                    Util.debugLog(exception.message.orEmpty())
                    return null
                }
            }
            if (inv == null) {
                val holder = state as? InventoryHolder
                if (holder == null) {
                    if (!createBackup) {
                        createBackup = Util.backupDatabase()
                        if (createBackup) delete(false)
                    } else {
                        delete(true)
                    }
                    plugin.logEvent(ShopRemoveLog(Util.getNilUniqueId(), "Inventory Invalid", saveToInfoStorage()))
                    Util.debugLog("Inventory doesn't exist anymore: $this shop was removed.")
                    return null
                }
                inv = holder.inventory
            }
            val event = ShopInventoryEvent(this, inv)
            event.callEvent()
            return event.inventory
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
            return attached.matches(item) && shopType != attached.getShopType()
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
    override fun isRealDouble(): Boolean {
        Util.ensureThread(false)
        return attachedShop?.matches(item) == true
    }

    override fun isLeftShop(): Boolean = leftShop

    override fun getAttachedShop(): ContainerShop? = attachedShop

    /**
     * Different with isDoubleShop, this method only check the shop is created on the double chest.
     */
    val isDoubleChestShop: Boolean
        get() {
            Util.ensureThread(false)
            return Util.isDoubleChest(location.block.blockData)
        }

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
    override fun isStackingShop(): Boolean = item.amount > 1

    /**
     * WARNING: This UUID will changed after plugin reload, shop reload or server restart DO NOT USE
     * IT TO STORE DATA!
     *
     * @return Random UUID
     */
    override fun getRuntimeRandomUniqueId(): UUID = runtimeRandomUniqueId

    /**
     * Gets the currency that shop use
     *
     * @return The currency name
     */
    override fun getCurrency(): String? = currency

    /**
     * Sets the currency that shop use
     *
     * @param currency The currency name; null to use default currency
     */
    override fun setCurrency(currency: String?) {
        this.currency = currency
        setDirty()
        update()
    }

    @Suppress("DEPRECATION")
    override fun openPreview(player: Player) {
        val preview = inventoryPreview ?: InventoryPreview(plugin, item.clone(), player.locale).also { inventoryPreview = it }
        preview.show(player)
    }

    override fun saveToInfoStorage(): ShopInfoStorage = ShopInfoStorage(
        location.world.name, BlockPosition.of(location), SimpleShopModerator.serialize(moderator), price,
        Util.serialize(item), if (unlimited) 1 else 0, shopType.toID(), saveExtraToYaml(), currency,
        disableDisplay, getTaxAccount()
    )

    private companion object {
        // 旧形式の看板判定用。現在は PersistentDataContainer で識別する
        private const val SHOP_SIGN_PREFIX = "§d§o §r"
        private val SIGN_FACES = arrayOf(BlockFace.EAST, BlockFace.NORTH, BlockFace.SOUTH, BlockFace.WEST)
    }
}
