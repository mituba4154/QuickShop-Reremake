/*
 * This file is a part of project QuickShop, the name is NCPCompatibilityModule.kt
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

package org.maxgamer.quickshop.util.compatibility

import org.bukkit.entity.Player
import org.maxgamer.quickshop.QuickShop
import org.maxgamer.quickshop.api.compatibility.AbstractQSCompatibilityModule
import java.lang.reflect.Method

/**
 * NoCheatPlus はコンパイル時の依存に含めないため、公開 API（NCPExemptionManager）をリフレクションで呼ぶ。
 */
class NCPCompatibilityModule(plugin: QuickShop) : AbstractQSCompatibilityModule(plugin) {
    private var exempt: Method? = null
    private var unexempt: Method? = null

    /**
     * Gets the CompatibilityModule provider name
     */
    override val name: String
        get() = "NoCheatPlus"

    override fun register() {
        val provider = requireNotNull(plugin.server.pluginManager.getPlugin(name))
        try {
            val api = Class.forName("fr.neatmonster.nocheatplus.hooks.NCPExemptionManager", false, provider.javaClass.classLoader)
            exempt = api.getMethod("exemptPermanently", Player::class.java)
            unexempt = api.getMethod("unexempt", Player::class.java)
        } catch (exception: ReflectiveOperationException) {
            throw IllegalStateException("NoCheatPlus exemption API is unavailable", exception)
        }
    }

    /**
     * Calls CompatibilityModule to toggle the detection status for player between on and off
     *
     * @param player The player
     * @param status On or Off
     */
    override fun toggle(player: Player, status: Boolean) {
        val method = checkNotNull(if (status) unexempt else exempt) { "NoCheatPlus compatibility module is not registered" }
        try {
            method.invoke(null, player)
        } catch (exception: ReflectiveOperationException) {
            throw IllegalStateException("NoCheatPlus exemption API failed", exception)
        }
    }
}
