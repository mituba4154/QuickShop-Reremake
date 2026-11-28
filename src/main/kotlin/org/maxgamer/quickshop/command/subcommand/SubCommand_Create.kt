/*
 * This file is a part of project QuickShop, the name is SubCommand_Create.kt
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

package org.maxgamer.quickshop.command.subcommand

import org.bukkit.Material
import org.bukkit.entity.Player
import org.bukkit.inventory.ItemStack
import org.bukkit.util.BlockIterator
import org.maxgamer.quickshop.QuickShop
import org.maxgamer.quickshop.api.command.CommandHandler
import org.maxgamer.quickshop.api.shop.ShopAction
import org.maxgamer.quickshop.command.LOOKING_DISTANCE
import org.maxgamer.quickshop.command.sendText
import org.maxgamer.quickshop.shop.SimpleInfo
import org.maxgamer.quickshop.shop.SimpleShopManager
import org.maxgamer.quickshop.util.MsgUtil
import org.maxgamer.quickshop.util.Util

class SubCommand_Create(private val plugin: QuickShop) : CommandHandler<Player> {
    private fun matchMaterial(itemName: String): Material? {
        Material.matchMaterial(itemName)?.takeIf { isValidMaterial(it) }?.let { return it }
        // 翻訳済みのアイテム名からも検索する
        val section = requireNotNull(MsgUtil.getItemi18n().getConfigurationSection("itemi18n"))
        val itemKey = section.getKeys(false).firstOrNull { itemName.equals(section.getString(it), ignoreCase = true) }
        return itemKey?.let { Material.matchMaterial(it) }?.takeIf { isValidMaterial(it) }
    }

    private fun isValidMaterial(material: Material?): Boolean = material != null && !material.isAir

    override fun onCommand(sender: Player, commandLabel: String, cmdArg: Array<String>) {
        var item = sender.inventory.itemInMainHand
        if (cmdArg.size <= 1) {
            if (item.type.isAir) {
                plugin.sendText(sender, "no-anythings-in-your-hand")
                return
            }
        } else {
            val material = matchMaterial(cmdArg[1])
            if (material == null) {
                plugin.sendText(sender, "item-not-exist", cmdArg[1])
                return
            }
            item = if (cmdArg.size > 2 && QuickShop.getPermissionManager().hasPermission(sender, "quickshop.create.stacks") && plugin.isAllowStack) {
                val amount = cmdArg[2].toIntOrNull()
                if (amount == null) {
                    plugin.sendText(sender, "not-a-number", cmdArg[2])
                    return
                }
                val maximum = maxOf(1, Util.getItemMaxStackSize(material))
                if (amount < 1 || amount > maximum) {
                    plugin.sendText(sender, "not-a-valid-amount", cmdArg[2])
                    return
                }
                ItemStack(material, amount)
            } else {
                ItemStack(material, 1)
            }
        }
        Util.debugLog("Pending task for material: $item")

        val blocks = BlockIterator(sender, LOOKING_DISTANCE)
        while (blocks.hasNext()) {
            val block = blocks.next()
            if (!Util.canBeShop(block)) {
                continue
            }
            val result = plugin.permissionChecker.canBuild(sender, block)
            if (!result.isSuccess) {
                plugin.sendText(sender, "3rd-plugin-build-check-failed", result.message)
                Util.debugLog("Failed to create shop because the protection check has failed! Reason:${result.message}")
                return
            }
            if (!plugin.shopManager.canBuildShop(sender, block, sender.facing)) {
                // As of the new checking system, most plugins will tell the
                // player why they can't create a shop there.
                // So telling them a message would cause spam etc.
                Util.debugLog("Util report you can't build shop there.")
                return
            }
            if (Util.isDoubleChest(block.blockData) && !QuickShop.getPermissionManager().hasPermission(sender, "quickshop.create.double")) {
                plugin.sendText(sender, "no-double-chests")
                return
            }
            if (Util.isBlacklisted(item) && !QuickShop.getPermissionManager().hasPermission(sender, "quickshop.bypass.${item.type.name}")) {
                plugin.sendText(sender, "blacklisted-item")
                return
            }

            // Send creation menu.
            val info = SimpleInfo(block.location, ShopAction.CREATE, item, block.getRelative(sender.facing.oppositeFace), false)
            plugin.shopManager.actions[sender.uniqueId] = info
            val price = cmdArg.firstOrNull()
            if (plugin.config.getBoolean("shop.create-needs-select-type")) {
                info.action = ShopAction.CREATE_TYPE_INPUT
                info.pendingCreateMessage = price
            } else if (price != null) {
                plugin.shopManager.handleChat(sender, price)
                return
            }
            (plugin.shopManager as SimpleShopManager).openCreationInventory(sender, info, price)
            return
        }
        plugin.sendText(sender, "not-looking-at-valid-shop-block")
    }

    override fun onTabComplete(sender: Player, commandLabel: String, cmdArg: Array<String>): List<String> {
        if (cmdArg.size == 1) {
            return listOf(plugin.text().of(sender, "tabcomplete.price").forLocale())
        }
        if (sender.inventory.itemInMainHand.type.isAir) {
            when (cmdArg.size) {
                2 -> return listOf(plugin.text().of(sender, "tabcomplete.item").forLocale())
                3 -> return listOf(plugin.text().of(sender, "tabcomplete.amount").forLocale())
            }
        }
        return emptyList()
    }
}
