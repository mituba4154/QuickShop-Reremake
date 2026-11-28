/*
 * This file is a part of project QuickShop, the name is Shop.kt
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

import org.bukkit.ChatColor
import org.bukkit.Location
import org.bukkit.NamespacedKey
import org.bukkit.block.Block
import org.bukkit.block.Sign
import org.bukkit.configuration.ConfigurationSection
import org.bukkit.entity.Player
import org.bukkit.inventory.Inventory
import org.bukkit.inventory.ItemStack
import org.bukkit.plugin.Plugin
import org.maxgamer.quickshop.QuickShop
import org.maxgamer.quickshop.api.chat.ComponentPackage
import org.maxgamer.quickshop.shop.ShopSignPersistentDataType
import java.util.UUID

/**
 * A shop
 */
interface Shop {
    /**
     * Add x ItemStack to the shop inventory
     *
     * @param item   The ItemStack you want add
     * @param amount How many you want add
     */
    fun add(item: ItemStack, amount: Int)

    /**
     * Add new staff to the moderators
     *
     * @param player New staff
     * @return Success
     */
    fun addStaff(player: UUID): Boolean

    /**
     * Execute buy action for player with x items.
     *
     * @param buyer          The player buying
     * @param buyerInventory The buyer inventory ( may not a player inventory )
     * @param loc2Drop       The location to drops items if player inventory are full
     * @param amount         How many buyed?
     */
    fun buy(buyer: UUID, buyerInventory: Inventory, loc2Drop: Location, amount: Int)

    /**
     * Check the display location, and teleport, respawn if needs.
     */
    fun checkDisplay()

    /**
     * Empty moderators team.
     */
    fun clearStaffs()

    /**
     * Clone new shop object. Not a deep clone.
     *
     * @return New shop object
     */
    fun clone(): Shop

    /**
     * Remove a staff from moderators
     *
     * @param player Staff
     * @return Success
     */
    fun delStaff(player: UUID): Boolean

    /**
     * Delete shop from ram, and database.
     */
    fun delete()

    /**
     * Delete shop from ram or ram and database
     *
     * @param memoryOnly true = only delete from ram, false = delete from both ram and database
     */
    fun delete(memoryOnly: Boolean)

    /**
     * Check shop is or not attacked the target block
     *
     * @param b Target block
     * @return isAttached
     */
    fun isAttached(b: Block): Boolean

    /**
     * Check the target ItemStack is matches with this shop's item.
     *
     * @param item Target ItemStack.
     * @return Matches
     */
    fun matches(item: ItemStack): Boolean

    /**
     * Execute codes when player click the shop will did things
     */
    fun onClick()

    /**
     * Load shop to the world
     */
    fun onLoad()

    /**
     * Unload shop from world
     */
    fun onUnload()

    /**
     * Get shop's owner name, it will return owner name or Admin Shop(i18n) when it is unlimited
     *
     * @param forceUsername Force returns username of shop
     * @return owner name
     */
    fun ownerName(forceUsername: Boolean): String

    /**
     * Get shop's owner name, it will return owner name or Admin Shop(i18n) when it is unlimited
     *
     * @return owner name
     */
    fun ownerName(): String

    /**
     * Remove x ItemStack from the shop inventory
     *
     * @param item   Want removed ItemStack
     * @param amount Want remove how many
     */
    fun remove(item: ItemStack, amount: Int)

    /**
     * Execute sell action for player with x items.
     *
     * @param seller          Seller
     * @param sellerInventory Seller's inventory ( may not a player inventory )
     * @param loc2Drop        The location to be drop if buyer inventory full ( if player enter a number that < 0, it will turn to buying item)
     * @param amount          How many sold?
     */
    fun sell(seller: UUID, sellerInventory: Inventory, loc2Drop: Location, amount: Int)

    /**
     * Generate new sign texts on shop's sign.
     */
    fun setSignText()

    /**
     * Get sign texts on shop's sign.
     *
     * @param locale The locale to be created for
     * @return String arrays represents sign texts:
     * Index | Content
     * Line 0: Header
     * Line 1: Shop Type
     * Line 2: Shop Item Name
     * Line 3: Price
     */
    fun getSignText(locale: String): List<ComponentPackage> {
        // 後方互換用
        throw UnsupportedOperationException()
    }

    /**
     * Set texts on shop's sign
     *
     * @param lines The texts you want set
     */
    fun setSignText(lines: List<ComponentPackage>)

    /**
     * Update shop data to database
     */
    fun update()

    /**
     * Get shop's item durability, if have.
     */
    val durability: Short

    /**
     * Shop item's ItemStack
     */
    var item: ItemStack

    /**
     * Refresh shop sign and display item
     */
    fun refresh()

    /**
     * Shop's location
     */
    val location: Location

    /**
     * This shop's moderators
     */
    var moderator: ShopModerator

    /**
     * Shop's owner UUID, can use Bukkit.getOfflinePlayer to convert to the OfflinePlayer.
     */
    var owner: UUID

    /**
     * Shop's price
     */
    var price: Double

    /**
     * Get shop remaining space.
     */
    val remainingSpace: Int

    /**
     * Get shop remaining stock.
     */
    val remainingStock: Int

    /**
     * Shop type
     */
    var shopType: ShopType

    /**
     * Get shop signs, may have multi signs
     */
    val signs: List<Sign>

    /**
     * Directly get all staffs.
     */
    val staffs: List<UUID>

    /**
     * Get shop is or not in buying mode
     */
    val isBuying: Boolean

    /**
     * Get this container shop is loaded or unloaded.
     */
    val isLoaded: Boolean

    /**
     * Get shop is or not in selling mode
     */
    val isSelling: Boolean

    /**
     * Shop is or not in Unlimited Mode (Admin Shop)
     */
    var isUnlimited: Boolean

    /**
     * Whether Shop is valid
     */
    val isValid: Boolean

    /**
     * Whether Shop is deleted
     */
    val isDeleted: Boolean

    /**
     * Get the shop display entity
     */
    val display: AbstractDisplayItem?

    /**
     * Shop is dirty (so shop will be save)
     */
    var isDirty: Boolean

    /**
     * Sets shop is dirty
     */
    fun setDirty()

    /**
     * Save the plugin extra data to Json format
     *
     * @return The json string
     */
    fun saveExtraToYaml(): String

    /**
     * Getting ConfigurationSection (extra data) instance of your plugin namespace)
     *
     * @param plugin The plugin and plugin name will used for namespace
     * @return ExtraSection, save it through Shop#setExtra. If you don't save it, it may randomly loose or save
     */
    fun getExtra(plugin: Plugin): ConfigurationSection

    /**
     * Save the extra data to the shop.
     *
     * @param plugin Plugin instace
     * @param data   The data table
     */
    fun setExtra(plugin: Plugin, data: ConfigurationSection)

    /**
     * Gets shop status is stacking shop
     */
    val isStackingShop: Boolean

    /**
     * WARNING: This UUID will changed after plugin reload, shop reload or server restart
     * DO NOT USE IT TO STORE DATA!
     */
    val runtimeRandomUniqueId: UUID

    /**
     * The currency that shop use; null to use default currency
     */
    var currency: String?

    /**
     * open a preview for shop item
     *
     * @param player The viewer
     */
    fun openPreview(player: Player)

    /**
     * Returns the current cached isLeftShop state of the Shop
     */
    val isLeftShop: Boolean

    /**
     * Returns the current cached isRealDouble state of the Shop
     */
    val isRealDouble: Boolean

    /**
     * Updates the attachedShop variable to reflect the currently attached shop, if any.
     * Also updates the left shop status.
     */
    fun updateAttachedShop()

    /**
     * Returns the attached shop object if any, otherwise null.
     */
    val attachedShop: Shop?

    /**
     * Getting ShopInfoStorage that you can use for storage the shop data
     *
     * @return ShopInfoStorage
     */
    fun saveToInfoStorage(): ShopInfoStorage

    /**
     * Getting if this shop has been disabled the display
     */
    var isDisableDisplay: Boolean

    /**
     * The shop tax account for using, it can be specific uuid or general tax account.
     * Set null to use general tax account.
     */
    var taxAccount: UUID?

    /**
     * Getting the shop tax account, it can be specific uuid or general tax account
     * Shop Tax Account, null if use general tax account
     */
    val taxAccountActual: UUID?

    /**
     * Claim a sign as shop sign (modern method)
     *
     * @param sign The shop sign
     */
    fun claimShopSign(sign: Sign)

    /**
     * Checks if a Sign is a ShopSign
     *
     * @param sign Target sign
     * @return Is shop info sign
     */
    @Suppress("DEPRECATION")
    fun isShopSign(sign: Sign): Boolean {
        // 新規の看板（全行が空）なら取得できる
        val lines = sign.lines
        if (lines[0].isEmpty() && lines[1].isEmpty() && lines[2].isEmpty() && lines[3].isEmpty()) {
            return true
        }
        // 既存のショップ看板（新形式）
        val shopSignStorage = sign.persistentDataContainer.get(SHOP_NAMESPACED_KEY, ShopSignPersistentDataType.INSTANCE)
        if (shopSignStorage != null) {
            return shopSignStorage.equals(location.world.name, location.blockX, location.blockY, location.blockZ)
        }
        // 既存のショップ看板（旧形式からの移行）。ショップのブロックに付いているか
        if (!isAttached(sign.block)) {
            return false
        }
        // 看板の内容で判定する
        if (lines[1].startsWith(SHOP_SIGN_PATTERN)) {
            return true
        }
        val plugin = QuickShop.getInstance()
        if (!plugin.config.getBoolean("legacy-updater.shop-sign", false)) {
            return false
        }
        val header = lines[0]
        val textManager = plugin.text()
        val ownerName = ownerName(true)
        // そのままの文字列で照合する
        var adminShopHeader = textManager.of("signs.header", textManager.of("admin-shop").forLocale()).forLocale()
        var userShopHeader = textManager.of("signs.header", ownerName).forLocale()
        if (header.contains(adminShopHeader) || header.contains(userShopHeader)) {
            return true
        }
        // 色無しで照合する（arg[0] は名前、arg[1] は色コード）
        adminShopHeader = ChatColor.stripColor(textManager.of("signs.header", textManager.of("admin-shop").forLocale(), "").forLocale()) ?: return false
        userShopHeader = ChatColor.stripColor(textManager.of("signs.header", ownerName, "").forLocale()) ?: return false
        return header.contains(adminShopHeader) || header.contains(userShopHeader)
    }

    /**
     * Check if this shop is free shop
     */
    val isFreeShop: Boolean

    /**
     * If this shop is always counting space or stocks, even is unlimited
     */
    var isAlwaysCountingContainer: Boolean
        get() = false
        set(value) {
            // 後方互換用
            throw UnsupportedOperationException("setAlwaysCountingContainer is not implemented")
        }

    companion object {
        @JvmField
        val SHOP_NAMESPACED_KEY: NamespacedKey = NamespacedKey(QuickShop.getInstance(), "shopsign")

        @JvmField
        val SHOP_SIGN_PATTERN: String = "§d§o "
    }
}
