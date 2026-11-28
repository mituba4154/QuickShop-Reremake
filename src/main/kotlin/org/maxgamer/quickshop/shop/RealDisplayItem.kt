/*
 * This file is a part of project QuickShop, the name is RealDisplayItem.kt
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

import org.bukkit.Bukkit
import org.bukkit.Location
import org.bukkit.entity.Entity
import org.bukkit.entity.Item
import org.bukkit.event.player.PlayerTeleportEvent
import org.bukkit.util.Vector
import org.maxgamer.quickshop.api.event.ShopDisplayItemDespawnEvent
import org.maxgamer.quickshop.api.event.ShopDisplayItemSpawnEvent
import org.maxgamer.quickshop.api.shop.AbstractDisplayItem
import org.maxgamer.quickshop.api.shop.DisplayType
import org.maxgamer.quickshop.api.shop.Shop
import org.maxgamer.quickshop.util.Util
import java.util.UUID

/**
 * ショップの上に実体のドロップアイテムを置く表示。エンティティはショップのリージョンで生成・操作する。
 *
 * 表示エンティティは永続化しない（[safeGuard] で `isPersistent = false`）。チャンクのアンロードや停止時に
 * ワールドへ保存されないため、Folia の停止処理で他リージョンの表示を消しに行く必要がない。
 * 永続化していた旧バージョンの表示が残っていても、エンティティの読み込み時（ChunkListener）と
 * [removeDupe]（ItemMeta の保護フラグで判定）で除去される。
 */
class RealDisplayItem internal constructor(shop: Shop) : AbstractDisplayItem(shop) {
    private var item: Item? = null

    override fun checkDisplayIsMoved(): Boolean {
        Util.ensureThread(false)
        val display = item ?: return false
        if (shop.isLeftShop) return false
        val location = displayLocation ?: return false
        // 別リージョンへ流された表示は位置を読まずに移動済みとみなす（修正はエンティティの所有スレッドで行う）
        if (!Bukkit.isOwnedByCurrentRegion(display)) return true
        // チェストの上に落ちる程度のずれ（0.6 ブロック）は許容する
        if (display.location.world != location.world) return true
        return display.location.distance(location) > 0.6
    }

    override fun checkDisplayNeedRegen(): Boolean {
        Util.ensureThread(false)
        return item?.isValid == false
    }

    override fun checkIsShopEntity(entity: Entity?): Boolean {
        Util.ensureThread(false)
        return entity is Item && checkIsGuardItemStack(entity.itemStack)
    }

    override fun fixDisplayMoved() {
        Util.ensureThread(false)
        val location = displayLocation ?: return
        val display = item ?: return
        // Folia では同期の Entity#teleport が使えないため、非同期テレポートをエンティティの所有スレッドから呼ぶ
        if (Bukkit.isOwnedByCurrentRegion(display)) {
            display.teleportAsync(location)
        } else if (PLUGIN.isEnabled) {
            display.scheduler.run(PLUGIN, {
                if (PLUGIN.isEnabled && display.isValid) display.teleportAsync(location)
            }, null)
        }
    }

    @Deprecated("Use fixDisplayMoved().", ReplaceWith("fixDisplayMoved()"))
    fun fixDisplayMovedOld() {
        Util.ensureThread(false)
        val display = item ?: return
        if (shop.isLeftShop) return
        val location = displayLocation ?: return
        Util.debugLog("Fixing moved Item displayItem ${display.uniqueId} at ${display.location}")
        display.teleportAsync(location, PlayerTeleportEvent.TeleportCause.UNKNOWN)
    }

    override fun fixDisplayNeedRegen() {
        Util.ensureThread(false)
        respawn()
    }

    override fun remove() {
        Util.ensureThread(false)
        val display = item
        if (display == null) {
            Util.debugLog("Ignore the Item removing because the Item is already gone or it's a left shop.")
            return
        }
        item = null
        guardedIstack = null
        if (Bukkit.isOwnedByCurrentRegion(display)) {
            display.remove()
        } else if (PLUGIN.isEnabled) {
            // 片付けなので予約済みなら無効化後に実行されても構わない。予約できない場合も永続化しないため保存には残らない
            display.scheduler.run(PLUGIN, { display.remove() }, null)
        }
        PLUGIN.server.pluginManager.callEvent(ShopDisplayItemDespawnEvent(shop, originalItemStack, DisplayType.REALITEM))
    }

    /**
     * 表示位置の周囲にある、このショップの表示（保護フラグ付きのアイテム）のうち管理中のもの以外を除去する。
     * 管理中の表示が無い場合も、旧バージョンの残留物などを除去する。
     * 検索は表示エンティティではなく表示位置を中心に行い、所有していないリージョンの範囲は Folia では触らない。
     */
    override fun removeDupe(): Boolean {
        Util.ensureThread(false)
        if (shop.isLeftShop) return false
        val keep = item?.uniqueId
        val centers = ArrayList<Location>(3)
        displayLocation?.let(centers::add)
        if (shop.isRealDouble) {
            centers += listOfNotNull(getDoubleShopDisplayLocations(true), getDoubleShopDisplayLocations(false))
        }
        val checked = HashSet<UUID>()
        var removed = false
        for (center in centers) {
            val world = center.world ?: continue
            if (!Bukkit.isOwnedByCurrentRegion(center)) continue
            for (entity in world.getNearbyEntities(center, 1.5, 1.5, 1.5)) {
                if (entity !is Item || entity.uniqueId == keep || !checked.add(entity.uniqueId)) continue
                if (!Bukkit.isOwnedByCurrentRegion(entity)) continue
                if (checkIsTargetShopDisplay(entity.itemStack, shop)) {
                    Util.debugLog("Removing a duped ItemEntity ${entity.uniqueId} at ${entity.location}")
                    entity.remove()
                    removed = true
                }
            }
        }
        return removed
    }

    override fun respawn() {
        Util.ensureThread(false)
        remove()
        spawn()
    }

    @Suppress("DEPRECATION")
    override fun safeGuard(entity: Entity) {
        Util.ensureThread(false)
        if (entity !is Item) {
            Util.debugLog("Failed to safeGuard ${entity.location}, cause target not a Item")
            return
        }
        if (PLUGIN.config.getBoolean("shop.display-item-use-name")) {
            entity.customName = Util.getItemStackName(originalItemStack)
            entity.isCustomNameVisible = true
        } else {
            entity.isCustomNameVisible = false
        }
        entity.pickupDelay = Int.MAX_VALUE
        entity.isSilent = true
        entity.isInvulnerable = true
        entity.portalCooldown = Int.MAX_VALUE
        entity.velocity = Vector(0.0, 0.1, 0.0)
        // 表示はショップの読み込みごとに作り直すので、ワールドに保存させない
        entity.isPersistent = false
    }

    override fun spawn() {
        Util.ensureThread(false)
        if (!PLUGIN.isEnabled || shop.isLeftShop || shop.isDeleted || !shop.isLoaded) return
        val world = shop.location.world
        if (world == null) {
            Util.debugLog("Canceled the displayItem spawning because the location in the world is null.")
            return
        }
        if (originalItemStack == null) {
            Util.debugLog("Canceled the displayItem spawning because the ItemStack is null.")
            return
        }
        val existing = item
        if (existing != null) {
            if (existing.isValid) {
                // 重複して生成せず、管理中の表示を使い続ける（位置ずれは checkDisplay が直す）
                Util.debugLog("Skipped spawning a DisplayItem because the shop already has a valid one: ${existing.uniqueId}")
                return
            }
            // 消えたエンティティへの参照は捨てて作り直す
            item = null
        }
        val location = displayLocation
        if (location == null || !Util.isDisplayAllowBlock(location.block.type)) {
            Util.debugLog("Can't spawn the displayItem because there is not an AIR block above the shopblock.")
            return
        }
        val event = ShopDisplayItemSpawnEvent(shop, originalItemStack, DisplayType.REALITEM)
        PLUGIN.server.pluginManager.callEvent(event)
        if (event.isCancelled) {
            Util.debugLog("Canceled the displayItem spawning because a plugin setCancelled the spawning event, usually this is a QuickShop Add on")
            return
        }
        val guarded = createGuardItemStack(originalItemStack, shop)
        guardedIstack = guarded
        val spawned = world.dropItem(location, guarded)
        spawned.itemStack = guarded
        item = spawned
        safeGuard(spawned)
        // 以前の表示（旧バージョンの残留物や片付け損ね）が残っていれば除去する
        removeDupe()
    }

    override val display: Entity?
        get() = item

    /**
     * Gets either the item spawn location of this item's chest, or the attached chest.
     * Used for checking for duplicates.
     *
     * @param thisItem Whether to check this item's spawn location or the attached chest's.
     * @return The display location of the item.
     */
    fun getDoubleShopDisplayLocations(thisItem: Boolean): Location? {
        Util.ensureThread(false)
        if (!shop.isRealDouble) return null
        val base = if (thisItem) shop.location else shop.attachedShop?.location ?: return null
        return base.clone().add(0.5, 1.2, 0.5)
    }

    override val isSpawned: Boolean get() {
        val display = item ?: return false
        // 左側のショップは隣のショップの表示を使う
        if (shop.isLeftShop) {
            val attached = shop.attachedShop
            if (attached is ContainerShop) {
                return attached.displayItem?.isSpawned == true
            }
        }
        return display.isValid
    }

    override fun toString(): String = "RealDisplayItem(item=$item)"
}
