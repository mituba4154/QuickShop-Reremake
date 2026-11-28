/*
 * This file is a part of project QuickShop, the name is ClearLaggListener.java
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

package org.maxgamer.quickshop.listener;

import org.bukkit.entity.Entity;
import org.bukkit.entity.Item;
import org.bukkit.event.Event;
import org.bukkit.event.EventPriority;
import org.bukkit.plugin.Plugin;
import org.maxgamer.quickshop.QuickShop;
import org.maxgamer.quickshop.api.shop.AbstractDisplayItem;
import org.maxgamer.quickshop.util.Util;
import org.maxgamer.quickshop.util.reload.ReloadResult;
import org.maxgamer.quickshop.util.reload.ReloadStatus;

import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.logging.Level;
import java.util.List;

public class ClearLaggListener extends AbstractQSListener {

    public ClearLaggListener(QuickShop plugin) {
        super(plugin);
    }

    @Override
    public void register() {
        Plugin clearLag = plugin.getServer().getPluginManager().getPlugin("ClearLag");
        if (clearLag == null || !clearLag.isEnabled()) {
            return;
        }
        try {
            Class<? extends Event> eventType = Class.forName("me.minebuilders.clearlag.events.EntityRemoveEvent",
                    false, clearLag.getClass().getClassLoader()).asSubclass(Event.class);
            Method getEntities = eventType.getMethod("getEntityList");
            Method removeEntity = eventType.getMethod("removeEntity", Entity.class);
            plugin.getServer().getPluginManager().registerEvent(eventType, this, EventPriority.HIGH,
                    (listener, event) -> excludeDisplays(event, getEntities, removeEntity), plugin, true);
        } catch (ReflectiveOperationException | LinkageError exception) {
            plugin.getLogger().log(Level.WARNING, "Could not enable ClearLag display protection", exception);
        }
    }

    private void excludeDisplays(Event event, Method getEntities, Method removeEntity)
            throws org.bukkit.event.EventException {
        try {
            List<?> entities = (List<?>) getEntities.invoke(event);
            List<Entity> protectedDisplays = new ArrayList<>();
            for (Object entity : entities) {
                if (entity instanceof Item item && AbstractDisplayItem.checkIsGuardItemStack(item.getItemStack())) {
                    protectedDisplays.add(item);
                }
            }
            for (Entity entity : protectedDisplays) {
                removeEntity.invoke(event, entity);
            }
            Util.debugLog("Prevented removal of " + protectedDisplays.size() + " QuickShop displays by ClearLag.");
        } catch (ReflectiveOperationException exception) {
            throw new org.bukkit.event.EventException(exception);
        }
    }

    /**
     * Callback for reloading
     *
     * @return Reloading success
     */
    @Override
    public ReloadResult reloadModule() {
        return ReloadResult.builder().status(ReloadStatus.SUCCESS).build();
    }
}
