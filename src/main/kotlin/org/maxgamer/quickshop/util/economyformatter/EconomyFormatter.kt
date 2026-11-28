/*
 * This file is a part of project QuickShop, the name is EconomyFormatter.kt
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

package org.maxgamer.quickshop.util.economyformatter

import org.bukkit.World
import org.maxgamer.quickshop.QuickShop
import org.maxgamer.quickshop.api.shop.Shop
import org.maxgamer.quickshop.util.Util
import org.maxgamer.quickshop.util.reload.ReloadResult
import org.maxgamer.quickshop.util.reload.ReloadStatus
import org.maxgamer.quickshop.util.reload.Reloadable

class EconomyFormatter(private val plugin: QuickShop) : Reloadable {
    @Volatile
    private var disableVaultFormat = false

    @Volatile
    private var settings = BuiltInEconomyFormatter.Settings.load(plugin)

    init {
        reloadModule()
        plugin.reloadManager.register(this)
    }

    override fun reloadModule(): ReloadResult {
        disableVaultFormat = plugin.config.getBoolean("shop.disable-vault-format", false)
        settings = BuiltInEconomyFormatter.Settings.load(plugin)
        return ReloadResult(ReloadStatus.SUCCESS, "Reload successfully.", null)
    }

    /**
     * Formats the given number according to how vault would like it. E.g. $50 or 5 dollars.
     *
     * @param n price
     * @return The formatted string.
     */
    fun format(n: Double, world: World, currency: String?): String? = format(n, disableVaultFormat, world, currency)

    /**
     * Formats the given number according to how vault would like it. E.g. $50 or 5 dollars.
     *
     * @param n    price
     * @param shop shop
     * @return The formatted string.
     */
    fun format(n: Double, shop: Shop): String = format(n, disableVaultFormat, shop.location.world, shop)

    fun format(n: Double, internalFormat: Boolean, world: World, shop: Shop?): String =
        format(n, internalFormat, world, shop?.currency)

    fun format(n: Double, internalFormat: Boolean, world: World, currency: String?): String {
        val economy = QuickShop.getInstance().economy
        if (internalFormat || economy == null) {
            return getInternalFormat(n, currency)
        }
        return try {
            val formatted = economy.format(n, world, currency)
            if (formatted.isNullOrEmpty()) {
                Util.debugLog("Use alternate-currency-symbol to formatting, Cause economy plugin returned null")
                getInternalFormat(n, currency)
            } else {
                formatted
            }
        } catch (e: NumberFormatException) {
            Util.debugLog("format", e.message.toString())
            Util.debugLog("format", "Use alternate-currency-symbol to formatting, Cause NumberFormatException")
            getInternalFormat(n, currency)
        }
    }

    private fun getInternalFormat(amount: Double, currency: String?): String = settings.format(plugin, amount, currency)
}
