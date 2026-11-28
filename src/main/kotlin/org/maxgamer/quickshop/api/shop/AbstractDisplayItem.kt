/*
 * This file is a part of project QuickShop, the name is AbstractDisplayItem.kt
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

import com.google.gson.JsonSyntaxException
import org.bukkit.Location
import org.bukkit.entity.Entity
import org.bukkit.inventory.ItemStack
import org.maxgamer.quickshop.QuickShop
import org.maxgamer.quickshop.shop.ShopProtectionFlag
import org.maxgamer.quickshop.util.JsonUtil
import org.maxgamer.quickshop.util.MsgUtil
import org.maxgamer.quickshop.util.Util
import org.maxgamer.quickshop.util.reload.ReloadResult
import org.maxgamer.quickshop.util.reload.ReloadStatus
import org.maxgamer.quickshop.util.reload.Reloadable
import java.util.logging.Level

/**
 * @author Netherfoam
 * A display item, that spawns a block above the chest and cannot be interacted
 * with.
 *
 * Java のサブクラス互換のため、protected フィールド（shop, originalItemStack, guardedIstack, PLUGIN）は
 * フィールドのまま公開する。
 */
abstract class AbstractDisplayItem protected constructor(
    @JvmField protected val shop: Shop
) : Reloadable {
    @JvmField
    protected val originalItemStack: ItemStack = shop.item.clone()

    @JvmField
    protected var guardedIstack: ItemStack? = null

    /**
     * Gets this display item should be remove
     */
    var isPendingRemoval: Boolean = false
        private set

    init {
        PLUGIN.reloadManager.register(this)
        @Suppress("LeakingThis")
        init()
    }

    protected open fun init() {
        if (PLUGIN.config.getBoolean("shop.display-allow-stacks")) {
            // 通常のスタック上限を超えないようにする
            originalItemStack.amount = minOf(originalItemStack.amount, originalItemStack.maxStackSize)
        } else {
            originalItemStack.amount = 1
        }
    }

    override fun reloadModule(): ReloadResult {
        init()
        return ReloadResult.builder().status(ReloadStatus.SUCCESS).build()
    }

    /**
     * Gets the original ItemStack (without protection mark, should same with shop trading item.
     *
     * @return ItemStack
     */
    open fun getOriginalItemStack(): ItemStack = originalItemStack

    /**
     * Check the display is or not moved.
     *
     * @return Moved
     */
    abstract fun checkDisplayIsMoved(): Boolean

    /**
     * Check the display is or not need respawn
     *
     * @return Need
     */
    abstract fun checkDisplayNeedRegen(): Boolean

    /**
     * Check target Entity is or not a QuickShop display Entity.
     *
     * @param entity Target entity
     * @return Is or not
     */
    abstract fun checkIsShopEntity(entity: Entity?): Boolean

    /**
     * Fix the display moved issue.
     */
    abstract fun fixDisplayMoved()

    /**
     * Fix display need respawn issue.
     */
    abstract fun fixDisplayNeedRegen()

    /**
     * Remove the display entity.
     */
    abstract fun remove()

    /**
     * Remove this shop's display in the whole world.(Not whole server)
     *
     * @return Success
     */
    abstract fun removeDupe(): Boolean

    /**
     * Respawn the displays, if it not exist, it will spawn new one.
     */
    abstract fun respawn()

    /**
     * Add the protect flags for entity or entity's hand item. Target entity will got protect by
     * QuickShop
     *
     * @param entity Target entity
     */
    abstract fun safeGuard(entity: Entity)

    /**
     * Spawn new Displays
     */
    abstract fun spawn()

    /**
     * Get the display entity
     */
    abstract val display: Entity?

    /**
     * Gets the display location for an item. If it is a double shop and it is not the left shop,
     * it will average the locations of the two chests comprising it to be perfectly in the middle.
     * If it is the left shop, it will return null since the left shop does not spawn an item.
     * Otherwise, it will give you the middle of the single chest.
     *
     * @return The Location that the item *should* be displaying at.
     */
    open val displayLocation: Location?
        get() {
            // TODO: Rewrite centering item feature, currently implement is buggy and mess
            Util.ensureThread(false)
            val location = shop.location
            if (shop.isRealDouble) {
                if (shop.isLeftShop) {
                    Util.debugLog("Shop is left shop, so location is null.")
                    return null
                }
                // 隣のショップが取れない場合は単体のチェストとして扱う
                val attached = shop.attachedShop ?: return location.clone().add(0.5, 1.2, 0.5)
                val avgX = (location.x + attached.location.x) / 2
                val avgZ = (location.z + attached.location.z) / 2
                return Location(location.world, avgX, location.y, avgZ, location.yaw, location.pitch).add(0.5, 1.2, 0.5)
            }
            return location.clone().add(0.5, 1.2, 0.5)
        }

    /**
     * Check the display is or not already spawned
     */
    abstract val isSpawned: Boolean

    /**
     * Sets this display item should be remove
     */
    open fun pendingRemoval() {
        isPendingRemoval = true
    }

    companion object {
        @JvmField
        protected val PLUGIN: QuickShop = QuickShop.getInstance()

        @Volatile
        private var notSupportVirtualItem = false

        @JvmStatic
        fun isNotSupportVirtualItem(): Boolean = notSupportVirtualItem

        @JvmStatic
        fun setNotSupportVirtualItem(notSupportVirtualItem: Boolean) {
            this.notSupportVirtualItem = notSupportVirtualItem
        }

        /**
         * Check the itemStack is contains protect flag.
         *
         * @param itemStack Target ItemStack
         * @return Contains protect flag.
         */
        @JvmStatic
        fun checkIsGuardItemStack(itemStack: ItemStack?): Boolean {
            if (!PLUGIN.isDisplayEnabled) return false
            if (getNowUsing() == DisplayType.VIRTUALITEM) return false
            Util.ensureThread(false)
            if (itemStack == null || !itemStack.hasItemMeta()) return false
            val meta = itemStack.itemMeta ?: return false
            if (!meta.hasLore()) return false
            for (lore in meta.lore.orEmpty()) {
                try {
                    if (!MsgUtil.isJson(lore)) continue
                    // 保護フラグとして読めれば表示アイテムとみなす（マークは常に既定値）
                    JsonUtil.getGson().fromJson(lore, ShopProtectionFlag::class.java) ?: continue
                    if (ShopProtectionFlag.getDefaultMark() == ShopProtectionFlag.getMark()) return true
                } catch (_: JsonSyntaxException) {
                    // 無視する
                }
            }
            return false
        }

        /**
         * Check the itemStack is target shop's display
         *
         * @param itemStack Target ItemStack
         * @param shop      Target shop
         * @return Is target shop's display
         */
        @JvmStatic
        fun checkIsTargetShopDisplay(itemStack: ItemStack, shop: Shop): Boolean {
            if (!itemStack.hasItemMeta()) return false
            val meta = itemStack.itemMeta ?: return false
            if (!meta.hasLore()) return false
            val shopLocation = shop.location.toString()
            var attachedShopLocation = "null"
            if (shop.isRealDouble) {
                attachedShopLocation = shop.attachedShop?.location.toString()
            }
            for (lore in meta.lore.orEmpty()) {
                try {
                    if (!lore.startsWith("{")) continue
                    val flag = JsonUtil.getGson().fromJson(lore, ShopProtectionFlag::class.java) ?: continue
                    if (ShopProtectionFlag.getMark() != ShopProtectionFlag.getDefaultMark()) continue
                    // Gson で読んだ値は null になり得る
                    val flagLocation: String? = flag.shopLocation
                    if (flagLocation == shopLocation || flagLocation == attachedShopLocation) return true
                } catch (_: JsonSyntaxException) {
                    // 無視する
                }
            }
            return false
        }

        /**
         * Get PLUGIN now is using which one DisplayType
         *
         * @return Using displayType.
         */
        @JvmStatic
        fun getNowUsing(): DisplayType {
            val displayType = DisplayType.fromID(PLUGIN.config.getInt("shop.display-type"))
            // VirtualDisplayItem が使えない場合は RealDisplayItem に戻す
            if (notSupportVirtualItem && displayType == DisplayType.VIRTUALITEM) {
                return fallback(displayType, DisplayType.REALITEM)
            }
            if (displayType == DisplayType.UNKNOWN) {
                return fallback(displayType, if (notSupportVirtualItem) DisplayType.REALITEM else DisplayType.VIRTUALITEM)
            }
            return displayType
        }

        private fun fallback(from: DisplayType, to: DisplayType): DisplayType {
            PLUGIN.config.set("shop.display-type", to.toID())
            PLUGIN.saveConfiguration()
            val name = if (to == DisplayType.REALITEM) "RealDisplayItem" else "VirtualDisplayItem"
            PLUGIN.logger.log(Level.WARNING, "Falling back to $name because ${from.name} type is unsupported")
            return to
        }

        /**
         * Create a new itemStack with protect flag.
         *
         * @param itemStack Old itemStack
         * @param shop      The shop
         * @return New itemStack with protect flag.
         */
        @JvmStatic
        @Suppress("DEPRECATION")
        fun createGuardItemStack(itemStack: ItemStack, shop: Shop): ItemStack {
            val stack = itemStack.clone()
            val meta = stack.itemMeta ?: PLUGIN.server.itemFactory.getItemMeta(stack.type)
            if (meta == null) {
                Util.debugLog("ItemStack $stack cannot getting or creating ItemMeta, failed to create guarded ItemStack.")
                return stack
            }
            if (PLUGIN.config.getBoolean("shop.display-item-use-name")) {
                if (meta.hasDisplayName()) {
                    meta.setDisplayName(meta.displayName)
                } else {
                    meta.setDisplayName(Util.getItemStackName(stack))
                }
            } else {
                meta.setDisplayName(null)
            }
            val protectFlag = JsonUtil.getGson().toJson(createShopProtectionFlag(stack, shop))
            meta.lore = arrayListOf(protectFlag)
            stack.itemMeta = meta
            return stack
        }

        /**
         * Create the shop protection flag for display item.
         *
         * @param itemStack The item stack
         * @param shop      The shop
         * @return ShopProtectionFlag obj
         */
        @JvmStatic
        fun createShopProtectionFlag(itemStack: ItemStack, shop: Shop): ShopProtectionFlag =
            ShopProtectionFlag(shop.location.toString(), Util.serialize(itemStack))
    }
}
