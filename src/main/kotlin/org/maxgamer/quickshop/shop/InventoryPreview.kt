/*
 * This file is a part of project QuickShop, the name is InventoryPreview.kt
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
import org.bukkit.ChatColor
import org.bukkit.NamespacedKey
import org.bukkit.entity.Player
import org.bukkit.event.Listener
import org.bukkit.inventory.Inventory
import org.bukkit.inventory.ItemStack
import org.maxgamer.quickshop.QuickShop
import org.maxgamer.quickshop.api.event.ShopInventoryPreviewEvent
import org.maxgamer.quickshop.util.Util
import org.maxgamer.quickshop.util.holder.QuickShopPreviewGUIHolder
import java.util.UUID

/**
 * A class to create a GUI item preview quickly
 */
class InventoryPreview(plugin: QuickShop, itemStack: ItemStack, locale: String) : Listener {
    private val plugin: QuickShop = QuickShop.getInstance()
    private val itemStack: ItemStack = itemStack.clone()
    private var inventory: Inventory? = null

    init {
        Util.ensureThread(false)
        val itemMeta = if (itemStack.hasItemMeta()) {
            this.itemStack.itemMeta
        } else {
            plugin.server.itemFactory.getItemMeta(itemStack.type)
        }
        val previewStr = plugin.text().of("quickshop-gui-preview").forLocale(locale).takeUnless { it.isNullOrEmpty() }
            ?: (ChatColor.RED.toString() + "FIXME: Do not set quickshop-gui-preview to null or empty string.")
        if (itemMeta != null) {
            val lore = itemMeta.lore
            // 既存の lore があれば末尾に追記する
            itemMeta.lore = if (lore != null) lore + previewStr else listOf(previewStr)
            itemMeta.persistentDataContainer.set(NAMESPACED_KEY, PreviewGuiPersistentDataType.INSTANCE, UUID.randomUUID())
            this.itemStack.itemMeta = itemMeta
        }
    }

    /**
     * Open the preview GUI for player.
     */
    fun show(player: Player?) {
        Util.ensureThread(false)
        if (player == null || player.isSleeping) return
        if (Util.fireCancellableEvent(ShopInventoryPreviewEvent(player, itemStack))) {
            Util.debugLog("Inventory preview was canceled by a plugin.")
            return
        }
        val preview = inventory ?: plugin.server.createInventory(
            QuickShopPreviewGUIHolder(), SIZE, plugin.text().of(player, "menu.preview").forLocale()
        ).also { created ->
            for (slot in 0 until SIZE) created.setItem(slot, itemStack)
            inventory = created
        }
        player.openInventory(preview)
    }

    fun close() {
        Util.ensureThread(false)
        val preview = inventory ?: return
        inventory = null
        for (viewer in preview.viewers.toList()) {
            // 閲覧者が別リージョンへ移動している場合は所有スレッドで閉じる
            if (Bukkit.isOwnedByCurrentRegion(viewer)) {
                viewer.closeInventory()
            } else {
                viewer.scheduler.run(plugin, { if (viewer.openInventory.topInventory === preview) viewer.closeInventory() }, null)
            }
        }
    }

    companion object {
        private const val SIZE = 9
        private val NAMESPACED_KEY = NamespacedKey(QuickShop.getInstance(), "preview-item")

        @JvmStatic
        @Deprecated("Use the inventory holder to identify preview inventories.")
        fun isPreviewItem(stack: ItemStack?): Boolean {
            if (stack == null || !stack.hasItemMeta()) return false
            val meta = stack.itemMeta ?: return false
            if (!meta.hasLore()) return false
            return meta.persistentDataContainer.get(NAMESPACED_KEY, PreviewGuiPersistentDataType.INSTANCE) != null
        }
    }
}
