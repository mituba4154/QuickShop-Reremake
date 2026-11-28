/*
 * This file is a part of project QuickShop, the name is VaultPermissionProvider.kt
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

package org.maxgamer.quickshop.permission

import net.milkbowl.vault.permission.Permission
import org.bukkit.OfflinePlayer
import org.bukkit.command.CommandSender
import org.maxgamer.quickshop.QuickShop
import org.maxgamer.quickshop.api.permission.PermissionProvider
import org.maxgamer.quickshop.api.permission.ProviderIsEmptyException

@Deprecated("Vault permission provider is no longer used")
class VaultPermissionProvider @Deprecated("Vault permission provider is no longer used") constructor() : PermissionProvider {
    private val api: Permission = QuickShop.getInstance().server.servicesManager
        .getRegistration(Permission::class.java)?.provider
        ?: throw ProviderIsEmptyException("Vault")

    /**
     * Test the sender has special permission
     *
     * @param sender     CommandSender
     * @param permission The permission want to check
     * @return hasPermission
     */
    override fun hasPermission(sender: CommandSender, permission: String): Boolean = api.has(sender, permission)

    /**
     * Get permission provider name
     *
     * @return The name of permission provider
     */
    override val name: String
        get() = "Vault"

    /**
     * Get the debug infos in provider
     *
     * プレイヤー以外（コンソール等）は OfflinePlayer にキャストできないためグループを引かない。
     *
     * @param sender     CommandSender
     * @param permission The permission want to check
     * @return Debug Infos
     */
    fun getDebugInfo(sender: CommandSender, permission: String): PermissionInformationContainer {
        if (sender !is OfflinePlayer) {
            return PermissionInformationContainer(sender, permission, null, "User is Console")
        }
        return PermissionInformationContainer(sender, permission, api.getPrimaryGroup(null, sender), null)
    }
}
