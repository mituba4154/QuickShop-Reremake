/*
 * This file is a part of project QuickShop, the name is IntegrationManager.kt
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

package org.maxgamer.quickshop.api.integration

interface IntegrationManager {
    /**
     * Getting read-only mapping for all registered modules
     *
     * @return All registered modules
     */
    val integrationMap: Map<String, IntegratedPlugin>

    /**
     * Getting all registered Integration modules
     *
     * @return All registered Integration
     */
    val integrations: List<IntegratedPlugin>

    /**
     * Re-execute a search task to register available modules if possible
     */
    fun searchAndRegisterPlugins()

    /**
     * Register custom integrated module to QuickShop integration system
     *
     * @param integratedPlugin custom integrated module
     */
    fun register(integratedPlugin: IntegratedPlugin)

    /**
     * Register custom integrated module to QuickShop integration system from a class
     *
     * @param integratedPluginClass custom integrated module class
     */
    fun register(integratedPluginClass: Class<out IntegratedPlugin>)

    /**
     * Register custom integrated module to QuickShop integration system from a plugin name
     *
     * @param integratedPluginName custom integrated module name
     */
    fun register(integratedPluginName: String)

    /**
     * Unregister integrated plugin from Integration system
     *
     * @param integratedPluginName plugin name
     */
    fun unregister(integratedPluginName: String)

    /**
     * Unregister all integrated plugin from Integration system
     */
    fun unregisterAll()

    /**
     * Unregister integrated plugin from Integration system
     *
     * @param integratedPlugin plugin
     */
    fun unregister(integratedPlugin: IntegratedPlugin)

    /**
     * Check if a integration has been registered
     *
     * @param integrationName The integration
     * @return Registered
     */
    fun isRegistered(integrationName: String): Boolean

    companion object {
        /**
         * Check if a class is Integration module
         *
         * @param clazz The class
         * @return Is Integration module
         */
        @JvmStatic
        fun isIntegrationClass(clazz: Class<*>): Boolean = clazz.getDeclaredAnnotation(IntegrationStage::class.java) != null
    }
}
