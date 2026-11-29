/*
 * This file is a part of project QuickShop, the name is PlayerListener.kt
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

package org.maxgamer.quickshop.listener

import com.google.common.cache.Cache
import com.google.common.cache.CacheBuilder
import org.bukkit.GameMode
import org.bukkit.Material
import org.bukkit.Sound
import org.bukkit.block.Block
import org.bukkit.entity.Player
import org.bukkit.event.Event
import org.bukkit.event.EventHandler
import org.bukkit.event.EventPriority
import org.bukkit.event.block.Action
import org.bukkit.event.block.BlockBreakEvent
import org.bukkit.event.inventory.InventoryCloseEvent
import org.bukkit.event.player.PlayerAnimationEvent
import org.bukkit.event.player.PlayerInteractEvent
import org.bukkit.event.player.PlayerJoinEvent
import org.bukkit.event.player.PlayerLocaleChangeEvent
import org.bukkit.event.player.PlayerMoveEvent
import org.bukkit.event.player.PlayerQuitEvent
import org.bukkit.event.player.PlayerTeleportEvent
import org.bukkit.inventory.EquipmentSlot
import org.bukkit.inventory.Inventory
import org.bukkit.util.BlockIterator
import org.maxgamer.quickshop.QuickShop
import org.maxgamer.quickshop.api.event.PlayerShopClickEvent
import org.maxgamer.quickshop.api.event.ShopClickEvent
import org.maxgamer.quickshop.api.shop.Info
import org.maxgamer.quickshop.api.shop.Shop
import org.maxgamer.quickshop.api.shop.ShopAction
import org.maxgamer.quickshop.shop.SimpleInfo
import org.maxgamer.quickshop.shop.SimpleShopManager
import org.maxgamer.quickshop.shop.trade.OwnerThreads
import org.maxgamer.quickshop.util.InteractUtil
import org.maxgamer.quickshop.util.MsgUtil
import org.maxgamer.quickshop.util.PermissionChecker
import org.maxgamer.quickshop.util.PlayerFinder
import org.maxgamer.quickshop.util.Util
import org.maxgamer.quickshop.util.reload.ReloadResult
import org.maxgamer.quickshop.util.reload.ReloadStatus
import java.util.UUID
import java.util.concurrent.TimeUnit
import kotlin.math.floor
import kotlin.math.min

class PlayerListener(plugin: QuickShop) : AbstractQSListener(plugin) {
    private val adventureClicks: Cache<UUID, Boolean> = CacheBuilder.newBuilder()
        .expireAfterWrite(1, TimeUnit.SECONDS).build()
    private var swapBehavior = readSwapBehavior()

    private fun readSwapBehavior(): Boolean = plugin.config.getBoolean("shop.interact.swap-click-behavior")

    @EventHandler(priority = EventPriority.LOW, ignoreCancelled = true)
    fun onClick(e: PlayerInteractEvent) {
        if (e.hand != EquipmentSlot.HAND) {
            return
        }
        val openControlPanel = if (e.action == Action.RIGHT_CLICK_BLOCK && e.clickedBlock != null) !swapBehavior else swapBehavior
        if (openControlPanel) {
            postControlPanel(e)
        } else {
            postTrade(e)
        }
    }

    /*
     * アドベンチャーモードで実際の PlayerInteractEvent が届いたことを記録する。
     * クライアントは操作パケットの後に腕振りパケットを送るため、直後の onAdventureClick がこの記録を消費し、
     * 同じクリックを擬似クリックとして二重に処理しない。他プラグインがキャンセルした操作も記録し、擬似クリックで迂回させない。
     */
    @EventHandler(priority = EventPriority.MONITOR)
    fun onAdventureInteract(e: PlayerInteractEvent) {
        if (e.player.gameMode == GameMode.ADVENTURE) {
            adventureClicks.put(e.player.uniqueId, true)
        }
    }

    @EventHandler(priority = EventPriority.LOW, ignoreCancelled = true)
    fun onAdventureClick(event: PlayerAnimationEvent) {
        val player = event.player
        if (player.gameMode != GameMode.ADVENTURE) {
            return
        }
        // 直前の操作イベントで処理済みのクリックなら、その記録を消費して終わる
        if (adventureClicks.asMap().remove(player.uniqueId) != null) {
            return
        }
        val focused = try {
            player.getTargetBlock(null, 5)
        } catch (exception: IllegalStateException) {
            // Not sure if this is server side bug, but we could ignore it this time
            // java.lang.IllegalStateException: Start block missed in BlockIterator
            // Could not pass event PlayerArmSwingEvent to QuickShop v5.1.0.9
            // https://github.com/PotatoCraft-Studio/QuickShop-Reremake/issues/212
            return
        }
        val interactEvent = PlayerInteractEvent(player,
            if (focused.type == Material.AIR) Action.LEFT_CLICK_AIR else Action.LEFT_CLICK_BLOCK,
            player.inventory.itemInMainHand,
            focused,
            player.facing.oppositeFace)
        if (!swapBehavior) {
            postTrade(interactEvent)
        } else {
            postControlPanel(interactEvent)
        }
    }

    private fun playClickSound(player: Player) {
        if (plugin.config.getBoolean("effect.sound.onclick")) {
            player.playSound(player.location, Sound.BLOCK_DISPENSER_FAIL, 80f, 1.0f)
        }
    }

    private fun postControlPanel(e: PlayerInteractEvent) {
        val b = e.clickedBlock ?: return
        if (!Util.isWallSign(b.type)) {
            return
        }
        val p = e.player
        val block = Util.getAttached(b) ?: return
        val controlPanelShop = plugin.shopManager.getShop(block.location, true) ?: return
        if (Util.canManageShop(p, controlPanelShop, "quickshop.other.control")) {
            MsgUtil.sendControlPanelInfo(p, controlPanelShop)
            playClickSound(p)
            controlPanelShop.setSignText()
            // Prevent use item by ancient
            if (e.action == Action.RIGHT_CLICK_BLOCK) {
                e.setUseItemInHand(Event.Result.DENY)
            }
        }
        // 看板の編集画面を開かせない（1.20 以降は看板を右クリックすると編集になる）
        e.isCancelled = true
    }

    private fun postTrade(e: PlayerInteractEvent) {
        val b = e.clickedBlock ?: return
        val p = e.player
        if (!Util.canBeShop(b) && !Util.isWallSign(b.type)) {
            return
        }
        val item = e.item
        // Get the shop, if that wasn't a shop, search nearby shops
        val shop = plugin.shopManager.getShop(b.location) ?: findNearbyShop(b, p)
        val permissions = QuickShop.getPermissionManager()
        if (shop != null && permissions.hasPermission(p, "quickshop.use")) {
            // Purchase handling
            openTrade(e, p, shop)
        } else if (e.useInteractedBlock() == Event.Result.ALLOW
            && shop == null
            && item != null
            && item.type != Material.AIR
            && permissions.hasPermission(p, "quickshop.create.sell")
            && p.gameMode != GameMode.CREATIVE
        ) {
            // Handles creating shops
            if (!InteractUtil.check(InteractUtil.Action.CREATE, p.isSneaking)
                || plugin.config.getBoolean("shop.disable-quick-create")
                || !plugin.shopManager.canBuildShop(p, b, e.blockFace)
            ) {
                // As of the new checking system, most plugins will tell the
                // player why they can't create a shop there.
                // So telling them a message would cause spam etc.
                return
            }
            if (Util.isDoubleChest(b.blockData) && !permissions.hasPermission(p, "quickshop.create.double")) {
                plugin.text().of(p, "no-double-chests").send()
                return
            }
            if (Util.isBlacklisted(item) && !permissions.hasPermission(p, "quickshop.bypass." + item.type.name)) {
                plugin.text().of(p, "blacklisted-item").send()
                return
            }
            if (b.type == Material.ENDER_CHEST // FIXME: Need a better impl
                && !permissions.hasPermission(p, "quickshop.create.enderchest")
            ) {
                return
            }
            if (Util.isWallSign(b.type)) {
                return
            }
            // Finds out where the sign should be placed for the shop
            var last: Block? = null
            val from = p.location.clone()
            from.y = b.y.toDouble()
            from.pitch = 0f
            val bIt = BlockIterator(from, 0.0, 7)
            while (bIt.hasNext()) {
                val n = bIt.next()
                if (n == b) {
                    break
                }
                last = n
            }
            // Send creation menu.
            val info = SimpleInfo(b.location, ShopAction.CREATE, item, last, false)
            plugin.shopManager.actions[p.uniqueId] = info
            if (plugin.config.getBoolean("shop.create-needs-select-type")) {
                info.action = ShopAction.CREATE_TYPE_INPUT
            }
            (plugin.shopManager as SimpleShopManager).openCreationInventory(p, info, null)
            // Prevent use item by ancient
            if (e.action == Action.RIGHT_CLICK_BLOCK) {
                e.setUseItemInHand(Event.Result.DENY)
            }
        }
    }

    /**
     * クリックしたブロック自体がショップでないとき、看板の貼り付き先またはダブルチェストのもう片方からショップを探す
     */
    private fun findNearbyShop(b: Block, p: Player): Shop? {
        if (Util.isWallSign(b.type)) {
            val attached = Util.getAttached(b) ?: return null
            return plugin.shopManager.getShop(attached.location, true)
        }
        if (Util.isDoubleChest(b.blockData)) {
            val attached = Util.getSecondHalf(b) ?: return null
            val secondHalfShop = plugin.shopManager.getShop(attached.location, true)
            // If player not the owner of the shop, make him select the second half of the shop
            // Otherwise owner will be able to create new double chest shop
            if (secondHalfShop != null && p.uniqueId != secondHalfShop.owner) {
                return secondHalfShop
            }
        }
        return null
    }

    private fun openTrade(e: PlayerInteractEvent, p: Player, shop: Shop) {
        if (!InteractUtil.check(InteractUtil.Action.TRADE, p.isSneaking)) {
            return
        }
        // Prevent use item by ancient
        e.setUseItemInHand(Event.Result.DENY)
        val event = PlayerShopClickEvent(shop, p)
        @Suppress("DEPRECATION")
        val eventOld = ShopClickEvent(shop)
        if (Util.fireCancellableEvent(event) || Util.fireCancellableEvent(eventOld)) {
            Util.debugLog("Ignore shop click, because some plugin cancel it.")
            return
        }
        playClickSound(p)
        val economy = plugin.economy ?: return
        val shopLocation = shop.location.clone()
        val playerId = p.uniqueId
        OwnerThreads.atLocation(plugin, shopLocation, {
            if (!Util.isLoaded(shopLocation) || shop.isDeleted || plugin.shopManager.getShop(shopLocation) !== shop) return@atLocation
            shop.onClick()
            shop.setSignText()
            val selling = shop.isSelling
            val available = if (selling) shop.remainingStock else shop.remainingSpace
            val account = if (selling) playerId else shop.owner
            val currency = shop.currency
            val world = shopLocation.world
            plugin.economyDispatcher.submit(economy, "balance for the trade menu") { economy.getBalance(account, world, currency) }
                .whenComplete { balance, failure ->
                    if (failure != null || balance == null) {
                        plugin.text().of(playerId, "purchase-failed").send()
                        return@whenComplete
                    }
                    OwnerThreads.forPlayer(plugin, playerId, { player -> openTradeMenu(player, shop, available, balance) }, {})
                }
        }, {})
    }

    /** プレイヤーのスレッドで取引画面を開く。[available] はショップのスレッドで数えた在庫または空き */
    private fun openTradeMenu(p: Player, shop: Shop, available: Int, balance: Double) {
        val price = shop.price
        val maximum = if (shop.isSelling) {
            getPlayerCanBuy(shop, balance, price, p.inventory, available)
        } else {
            getPlayerCanSell(shop, balance, price, p.inventory, available)
        }
        val actions = plugin.shopManager.actions
        val info: Info = SimpleInfo(shop.location, ShopAction.BUY, null, null, shop, false)
        actions[p.uniqueId] = info
        val manager = plugin.shopManager as SimpleShopManager
        plugin.shopInventory.openTrade(p, shop, manager.format(price, shop), maximum, available,
            { amount -> manager.handleActionInput(p, info, amount) },
            { actions.remove(p.uniqueId, info) })
    }

    private fun getPlayerCanBuy(shop: Shop, traderBalance: Double, price: Double, playerInventory: Inventory, remainingStock: Int): Int {
        val isContainerCountingNeeded = shop.isUnlimited && !shop.isAlwaysCountingContainer
        val space = Util.countSpace(playerInventory, shop)
        if (shop.isFreeShop) { // Free shop
            return if (isContainerCountingNeeded) space else min(remainingStock, space)
        }
        var itemAmount = min(space, floor(traderBalance / price).toInt())
        if (!isContainerCountingNeeded) {
            itemAmount = min(itemAmount, remainingStock)
        }
        return itemAmount.coerceAtLeast(0)
    }

    private fun getPlayerCanSell(shop: Shop, ownerBalance: Double, price: Double, playerInventory: Inventory, remainingSpace: Int): Int {
        val isContainerCountingNeeded = shop.isUnlimited && !shop.isAlwaysCountingContainer
        var items = Util.countItems(playerInventory, shop)
        if (shop.isFreeShop) {
            return if (isContainerCountingNeeded) items else min(remainingSpace, items)
        }
        val ownerCanAfford = (ownerBalance / price).toInt()
        if (!isContainerCountingNeeded) {
            // Amount check player amount and shop empty slot
            items = min(items, remainingSpace)
            // Amount check player selling item total cost and the shop owner's balance
            items = min(items, ownerCanAfford)
        } else if (plugin.config.getBoolean("shop.pay-unlimited-shop-owners")) {
            // even if the shop is unlimited, the config option pay-unlimited-shop-owners is set to true,
            // the unlimited shop owner should have enough money.
            items = min(items, ownerCanAfford)
        }
        return items.coerceAtLeast(0)
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    fun onInventoryClose(e: InventoryCloseEvent) {
        try {
            // ignored as workaround, GH-303
            val location = e.inventory.location ?: return
            // Cannot tick distance manager while unloading playerchunks
            // https://github.com/pl3xgaming/Purpur/issues/631
            if (!Util.isLoaded(location)) {
                return
            }
            // 閉じたコンテナがプレイヤーと別のリージョンにある場合（Folia）は、そのリージョンで看板を更新する
            Util.mainThreadRun(location) {
                if (Util.isLoaded(location)) {
                    plugin.shopManager.getShopIncludeAttached(location)?.setSignText()
                }
            }
        } catch (_: NullPointerException) {
            // for strange NPE from spigot API fix
        }
    }

    @EventHandler(ignoreCancelled = true, priority = EventPriority.MONITOR)
    fun onJoin(e: PlayerJoinEvent) {
        val player = e.player
        Util.debugLog("Player " + player.name + " using locale " + player.locale + ": " + plugin.text().of(player, "file-test").forLocale())
        PlayerFinder.updateIfNeeded(player)
        // 中断した取引で渡せなかったアイテム（受け取り待ち）を渡す
        (plugin.shopManager as? SimpleShopManager)?.tradeCoordinator?.deliverPending(player)
        // Notify the player any messages they were sent
        if (plugin.config.getBoolean("shop.auto-fetch-shop-messages")) {
            // Run Task later to make sure locale is correct
            player.scheduler.runDelayed(plugin, { MsgUtil.flush(player) }, null, 50)
        }
    }

    @EventHandler(ignoreCancelled = true, priority = EventPriority.MONITOR)
    fun onJoin(e: PlayerLocaleChangeEvent) {
        Util.debugLog("Player " + e.player.name + " using new locale " + e.locale + ": " + plugin.text().of(e.player, "file-test").forLocale(e.locale))
    }

    @EventHandler(ignoreCancelled = true)
    fun onPlayerQuit(e: PlayerQuitEvent) {
        // Remove them from the menu
        plugin.shopManager.actions.remove(e.player.uniqueId)
        adventureClicks.invalidate(e.player.uniqueId)
    }

    @EventHandler(ignoreCancelled = true)
    fun onTeleport(e: PlayerTeleportEvent) {
        onMove(PlayerMoveEvent(e.player, e.from, e.to))
    }

    /*
     * Cancels the menu for broken shop block
     */
    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    fun onPlayerBreakShopCreationChest(event: BlockBreakEvent) {
        if (event is PermissionChecker.FakeBlockBreakEvent) {
            return
        }
        val player = event.player
        val actionMap = plugin.shopManager.actions
        val info = actionMap[player.uniqueId] ?: return
        if (info.location == event.block.location) {
            actionMap.remove(player.uniqueId)
            sendCancelledMessage(player, info)
        }
    }

    /*
     * Waits for a player to move too far from a shop, then cancels the menu.
     */
    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    fun onMove(e: PlayerMoveEvent) {
        val p = e.player
        val info = plugin.shopManager.actions[p.uniqueId] ?: return
        val loc1 = info.location
        val loc2 = p.location
        if (loc1.world != loc2.world || loc1.distanceSquared(loc2) > 25) {
            sendCancelledMessage(p, info)
            Util.debugLog(p.name + " too far with the shop location.")
            plugin.shopManager.actions.remove(p.uniqueId)
        }
    }

    private fun sendCancelledMessage(player: Player, info: Info) {
        when (info.action) {
            ShopAction.BUY -> plugin.text().of(player, "shop-purchase-cancelled").send()
            ShopAction.CREATE, ShopAction.CREATE_TYPE_INPUT -> plugin.text().of(player, "shop-creation-cancelled").send()
            else -> Unit
        }
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    fun onDyeing(e: PlayerInteractEvent) {
        val item = e.item
        if (e.action != Action.RIGHT_CLICK_BLOCK || item == null || !Util.isDyes(item.type)) {
            return
        }
        val block = e.clickedBlock
        if (block == null || !Util.isWallSign(block.type)) {
            return
        }
        val attachedBlock = Util.getAttached(block)
        if (attachedBlock == null || plugin.shopManager.getShopIncludeAttached(attachedBlock.location) == null) {
            return
        }
        e.isCancelled = true
        Util.debugLog("Disallow " + e.player.name + " dye the shop sign.")
    }

    /**
     * Callback for reloading
     *
     * @return Reloading success
     */
    override fun reloadModule(): ReloadResult {
        swapBehavior = readSwapBehavior()
        return ReloadResult.builder().status(ReloadStatus.SUCCESS).build()
    }
}
