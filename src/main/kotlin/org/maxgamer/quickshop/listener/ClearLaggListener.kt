/*
 * This file is a part of project QuickShop, the name is ClearLaggListener.kt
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

package org.maxgamer.quickshop.listener

import org.bukkit.entity.Entity
import org.bukkit.entity.Item
import org.bukkit.event.Event
import org.bukkit.event.EventException
import org.bukkit.event.EventPriority
import org.maxgamer.quickshop.QuickShop
import org.maxgamer.quickshop.api.shop.AbstractDisplayItem
import org.maxgamer.quickshop.util.Util
import org.maxgamer.quickshop.util.reload.ReloadResult
import org.maxgamer.quickshop.util.reload.ReloadStatus
import java.lang.reflect.Method
import java.util.logging.Level

class ClearLaggListener(plugin: QuickShop) : AbstractQSListener(plugin) {

    override fun register() {
        val clearLag = plugin.server.pluginManager.getPlugin("ClearLag")
        if (clearLag == null || !clearLag.isEnabled) {
            return
        }
        if (Util.isFolia()) {
            // ClearLag は Folia を公式にサポートしていない。EntityRemoveEvent は全ワールドのエンティティをまとめた
            // 一覧で、どのリージョンのスレッドから発火するか保証されないため、一覧の各アイテムの ItemStack を読むと
            // 所有していないリージョンのエンティティに触れてしまう。無理に動かさず、この保護だけを無効にする。
            plugin.logger.warning("Disabled the ClearLag display protection on Folia: ClearLag does not officially support Folia, " +
                "and its EntityRemoveEvent lists entities from every region, which QuickShop cannot inspect safely from the event thread. " +
                "Display items removed by ClearLag will be respawned by the display check.")
            return
        }
        try {
            // ClearLag はコンパイル時依存に含めないため、イベントとメソッドはリフレクションで解決する
            val eventType = Class.forName("me.minebuilders.clearlag.events.EntityRemoveEvent", false,
                clearLag.javaClass.classLoader).asSubclass(Event::class.java)
            val getEntities = eventType.getMethod("getEntityList")
            val removeEntity = eventType.getMethod("removeEntity", Entity::class.java)
            plugin.server.pluginManager.registerEvent(eventType, this, EventPriority.HIGH,
                { _, event -> excludeDisplays(event, getEntities, removeEntity) }, plugin, true)
        } catch (exception: ReflectiveOperationException) {
            plugin.logger.log(Level.WARNING, "Could not enable ClearLag display protection", exception)
        } catch (exception: LinkageError) {
            plugin.logger.log(Level.WARNING, "Could not enable ClearLag display protection", exception)
        }
    }

    @Throws(EventException::class)
    private fun excludeDisplays(event: Event, getEntities: Method, removeEntity: Method) {
        try {
            val entities = getEntities.invoke(event) as List<*>
            val protectedDisplays = entities.filterIsInstance<Item>()
                .filter { AbstractDisplayItem.checkIsGuardItemStack(it.itemStack) }
            for (entity in protectedDisplays) {
                removeEntity.invoke(event, entity)
            }
            Util.debugLog("Prevented removal of ${protectedDisplays.size} QuickShop displays by ClearLag.")
        } catch (exception: ReflectiveOperationException) {
            throw EventException(exception)
        }
    }

    /**
     * Callback for reloading
     *
     * @return Reloading success
     */
    override fun reloadModule(): ReloadResult = ReloadResult.builder().status(ReloadStatus.SUCCESS).build()
}
