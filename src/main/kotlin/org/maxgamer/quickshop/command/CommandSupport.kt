/*
 * This file is a part of project QuickShop, the name is CommandSupport.kt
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

// サブコマンド間で重複していた処理をまとめた内部ヘルパー（Kotlin からのみ利用する）
package org.maxgamer.quickshop.command

import org.bukkit.Bukkit
import org.bukkit.command.CommandSender
import org.bukkit.entity.LivingEntity
import org.bukkit.entity.Player
import org.bukkit.util.BlockIterator
import org.maxgamer.quickshop.QuickShop
import org.maxgamer.quickshop.api.command.CommandContainer
import org.maxgamer.quickshop.api.shop.Shop
import org.maxgamer.quickshop.shop.ContainerShop
import org.maxgamer.quickshop.shop.SimpleShopManager
import org.maxgamer.quickshop.util.MsgUtil
import org.maxgamer.quickshop.util.Util
import java.util.logging.Level

/** 視線の先を辿る最大ブロック数 */
internal const val LOOKING_DISTANCE = 10

/** 他人のショップを操作するコマンドで共通に使う権限 */
internal const val OTHER_CONTROL_PERMISSION = "quickshop.other.control"

/** 言語ファイルのメッセージを送信する。 */
internal fun QuickShop.sendText(sender: CommandSender, key: String, vararg args: Any?) {
    text().of(sender, key, *args).send()
}

/**
 * 視線の先 [LOOKING_DISTANCE] ブロック以内にあり、[accept] を満たす最初のショップを返す。
 */
internal inline fun QuickShop.findLookingShop(viewer: LivingEntity, accept: (Shop) -> Boolean = { true }): Shop? {
    val blocks = BlockIterator(viewer, LOOKING_DISTANCE)
    while (blocks.hasNext()) {
        val shop = shopManager.getShop(blocks.next().location) ?: continue
        if (accept(shop)) {
            return shop
        }
    }
    return null
}

/**
 * 視線の先のショップに [action] を実行する。見つからなければ not-looking-at-shop を送る。
 */
internal inline fun QuickShop.withLookingShop(player: Player, action: (Shop) -> Unit) {
    val shop = findLookingShop(player)
    if (shop == null) {
        sendText(player, "not-looking-at-shop")
    } else {
        action(shop)
    }
}

/**
 * ショップのモデレーター（所有者・スタッフ）か [otherPermission] を持つか確認し、
 * どちらでもなければ [deniedKey] のメッセージを送って false を返す。
 */
internal fun QuickShop.ensureCanManage(player: Player, shop: Shop, otherPermission: String, deniedKey: String = "no-permission"): Boolean {
    if (Util.canManageShop(player, shop, otherPermission)) {
        return true
    }
    sendText(player, deniedKey)
    return false
}

/**
 * ショップを所有するスレッドで [action] を実行する。既に所有スレッド上なら（Paper のメインスレッドを含む）即座に実行し、
 * そうでなければそのリージョンへ、ワールドが読み込まれていなければグローバルリージョンへ回す。
 */
internal fun QuickShop.runOnShopThread(shop: Shop, action: () -> Unit) {
    val location = shop.location
    val task = Runnable {
        try {
            action()
        } catch (failure: RuntimeException) {
            logger.log(Level.WARNING, "Failed to process the shop $shop", failure)
        }
    }
    try {
        when {
            // Folia の isPrimaryThread はどのリージョンスレッドでも真になるので、その場では実行しない
            !location.isWorldLoaded -> Bukkit.getGlobalRegionScheduler().execute(this, task)
            Bukkit.isOwnedByCurrentRegion(location) -> task.run()
            else -> Bukkit.getRegionScheduler().execute(this, location, task)
        }
    } catch (failure: RuntimeException) {
        logger.log(Level.WARNING, "Failed to schedule the task for the shop $shop", failure)
    }
}

/**
 * 多数のショップへの一括操作を、グローバルリージョンから 1 ティックあたり [SHOP_BATCH_PER_TICK] 件ずつ振り分ける
 * （タスクを一度に大量生成しない）。[dispatch] は各ショップについて一度呼ばれ、所有スレッドへの引き継ぎは呼び出し側が行う。
 * 振り分けを終えたら [done] を呼ぶ。QuickShop が無効化されたら残りは処理しない。
 */
internal fun QuickShop.dispatchShopsInBatches(shops: Collection<Shop>, dispatch: (Shop) -> Unit, done: () -> Unit = {}) {
    val pending = java.util.ArrayDeque(shops)
    fun next() {
        if (!isEnabled) return
        var sent = 0
        while (sent < SHOP_BATCH_PER_TICK) {
            val shop = pending.pollFirst() ?: break
            sent++
            try {
                dispatch(shop)
            } catch (failure: RuntimeException) {
                logger.log(Level.WARNING, "Failed to dispatch the bulk operation for $shop", failure)
            }
        }
        if (pending.isEmpty()) done() else Bukkit.getGlobalRegionScheduler().runDelayed(this, { next() }, 1)
    }
    Bukkit.getGlobalRegionScheduler().execute(this) { next() }
}

private const val SHOP_BATCH_PER_TICK = 64

/** ショップを所有するスレッドで、まだ削除されていなければ削除する。 */
internal fun QuickShop.deleteOnShopThread(shop: Shop) {
    // ワールドが読み込まれていなければ、看板に触れずに削除し、看板の撤去はチャンクの読み込み時に行う
    if (!shop.location.isWorldLoaded && shop is org.maxgamer.quickshop.shop.ContainerShop) {
        Bukkit.getGlobalRegionScheduler().execute(this) {
            if (!shop.isDeleted && !shop.deleteInUnloadedWorld()) {
                logger.warning("Could not delete the shop $shop in an unloaded world.")
            }
        }
        return
    }
    runOnShopThread(shop) {
        if (!shop.isDeleted) {
            shop.delete()
        }
    }
}

/** コマンドが現在無効化されているか */
internal val CommandContainer.isCurrentlyDisabled: Boolean
    get() = isDisabled || disabledSupplier?.get() == true

/** 無制限ショップの切り替えと通知。[showPanel] が true なら操作パネルも再表示する。 */
internal fun QuickShop.toggleUnlimited(sender: Player, shop: Shop, showPanel: Boolean) {
    shop.isUnlimited = !shop.isUnlimited
    shop.update()
    if (showPanel) {
        MsgUtil.sendControlPanelInfo(sender, shop)
    }
    val ownerChange = config.getBoolean("unlimited-shop-owner-change")
    if (shop.isUnlimited) {
        sendText(sender, "command.toggle-unlimited.unlimited")
        if (ownerChange) {
            shopManager.migrateOwnerToUnlimitedShopOwner(shop)
            sendText(sender, "unlimited-shop-owner-changed", (shopManager as SimpleShopManager).cacheUnlimitedShopAccount?.name)
        }
        return
    }
    sendText(sender, "command.toggle-unlimited.limited")
    if (ownerChange) {
        sendText(sender, "unlimited-shop-owner-keeped")
    }
}

/** コンテナを常に数えるかの切り替えと通知。 */
internal fun QuickShop.toggleAlwaysCounting(sender: Player, shop: Shop, showPanel: Boolean) {
    shop.isAlwaysCountingContainer = !shop.isAlwaysCountingContainer
    shop.update()
    if (showPanel) {
        MsgUtil.sendControlPanelInfo(sender, shop)
    }
    if (shop.isAlwaysCountingContainer) {
        sendText(sender, "command.toggle-always-counting.counting")
    } else {
        sendText(sender, "command.toggle-always-counting.not-counting")
    }
}

/** ショップの在庫を空にして通知する。 */
internal fun QuickShop.emptyShop(sender: Player, shop: Shop, showPanel: Boolean) {
    if (shop !is ContainerShop) {
        sendText(sender, "not-looking-at-shop")
        return
    }
    val inventory = shop.inventory
    if (inventory == null) {
        Util.debugLog("Inventory is empty! $shop")
        return
    }
    inventory.clear()
    if (showPanel) {
        MsgUtil.sendControlPanelInfo(sender, shop)
    }
    sendText(sender, "empty-success")
}
