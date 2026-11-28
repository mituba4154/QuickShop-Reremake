/*
 * This file is a part of project QuickShop, the name is AbstractEconomy.kt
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

package org.maxgamer.quickshop.api.economy

import org.bukkit.World
import org.maxgamer.quickshop.QuickShop
import org.maxgamer.quickshop.economy.EconomyLock
import org.maxgamer.quickshop.util.reload.ReloadResult
import org.maxgamer.quickshop.util.reload.ReloadStatus
import org.maxgamer.quickshop.util.reload.Reloadable
import java.util.UUID

/**
 * Abstract Economy Core
 */
abstract class AbstractEconomy : EconomyCore, Reloadable {

    abstract override fun toString(): String

    /**
     * Transfer specific amount of currency from A to B
     * (Developer: This is low layer of Economy System, use EconomyTransaction if possible)
     *
     * @param from     The player who is paying money
     * @param to       The player who is receiving money
     * @param amount   The amount to transfer
     * @param world    The transaction world
     * @param currency The currency name
     * @return successed
     */
    override fun transfer(from: UUID, to: UUID, amount: Double, world: World, currency: String?): Boolean {
        if (!isValid) {
            return false
        }
        // 残高確認から入金・返金までを一つの単位として直列化する。
        return EconomyLock.withLock({
            if (getBalance(from, world, currency) < amount || !withdraw(from, amount, world, currency)) {
                return@withLock false
            }
            if (deposit(to, amount, world, currency)) {
                return@withLock true
            }
            // 入金に失敗したので引き落とし分を返す。
            if (!deposit(from, amount, world, currency)) {
                QuickShop.getInstance().logger.severe(
                    "Economy transfer refund failed: $amount was withdrawn from $from but could not be deposited to $to " +
                        "nor refunded (world=${world.name}, currency=$currency)"
                )
            }
            false
        }, { false })
    }

    override val name: String
        get() = "BuiltIn-Economy Processor"

    /**
     * Callback for reloading
     *
     * @return Reloading success
     */
    override fun reloadModule(): ReloadResult = ReloadResult(ReloadStatus.SUCCESS, null, null)

    companion object {
        /**
         * Getting QuickShop now using type of Economy
         *
         * @return Economy type that QuickShop now using
         */
        @JvmStatic
        fun getNowUsing(): EconomyType = EconomyType.fromID(QuickShop.getInstance().config.getInt("economy-type"))
    }
}
