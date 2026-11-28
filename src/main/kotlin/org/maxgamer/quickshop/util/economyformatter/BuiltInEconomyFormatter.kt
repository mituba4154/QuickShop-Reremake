/*
 * This file is a part of project QuickShop, the name is BuiltInEconomyFormatter.kt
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

import org.maxgamer.quickshop.QuickShop
import org.maxgamer.quickshop.util.MsgUtil
import org.maxgamer.quickshop.util.Util
import org.maxgamer.quickshop.util.reload.ReloadResult
import org.maxgamer.quickshop.util.reload.ReloadStatus
import org.maxgamer.quickshop.util.reload.Reloadable

/**
 * 経済プロバイダーの書式を使わない内部書式。
 * 設定の読み込みと書式化は別スレッド（Folia のリージョンスレッドなど）で同時に起こり得るため、
 * 記号表は差し替えで更新し、読み取り中に変更されないようにする。
 */
class BuiltInEconomyFormatter(private val plugin: QuickShop) : Reloadable {
    @Volatile
    private var settings = Settings.load(plugin)

    init {
        plugin.reloadManager.register(this)
    }

    override fun reloadModule(): ReloadResult {
        settings = Settings.load(plugin)
        return ReloadResult(ReloadStatus.SUCCESS, "Reload successfully.", null)
    }

    fun getInternalFormat(amount: Double, currency: String?): String = settings.format(plugin, amount, currency)

    /**
     * 書式設定のスナップショット。[EconomyFormatter] と共用する。
     */
    internal class Settings(
        private val useDecimalFormat: Boolean,
        private val currencySymbolOnRight: Boolean,
        private val currencySymbols: Map<String, String>
    ) {
        fun format(plugin: QuickShop, amount: Double, currency: String?): String {
            val formatted = if (useDecimalFormat) MsgUtil.decimalFormat(amount) else amount.toString()
            val symbol = if (currency.isNullOrEmpty()) {
                Util.debugLog("Format: Currency is null")
                plugin.config.getString("shop.alternate-currency-symbol", "$")
            } else {
                Util.debugLog("Format: Currency is: [$currency]")
                currencySymbols[currency] ?: currency
            }
            return if (currencySymbolOnRight) formatted + symbol else symbol + formatted
        }

        companion object {
            fun load(plugin: QuickShop): Settings {
                val symbols = HashMap<String, String>()
                for (entry in plugin.config.getStringList("shop.alternate-currency-symbol-list")) {
                    val splits = entry.split(";", limit = 2)
                    if (splits.size < 2) {
                        plugin.logger.warning("Invalid entry in alternate-currency-symbol-list: $entry")
                        continue
                    }
                    symbols[splits[0]] = splits[1]
                }
                return Settings(
                    plugin.config.getBoolean("use-decimal-format", false),
                    plugin.config.getBoolean("shop.currency-symbol-on-right", false),
                    symbols
                )
            }
        }
    }
}
