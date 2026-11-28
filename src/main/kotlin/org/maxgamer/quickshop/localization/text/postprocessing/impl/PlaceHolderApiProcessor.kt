/*
 * This file is a part of project QuickShop, the name is PlaceHolderApiProcessor.kt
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

package org.maxgamer.quickshop.localization.text.postprocessing.impl

import org.bukkit.Bukkit
import org.bukkit.OfflinePlayer
import org.bukkit.command.CommandSender
import org.bukkit.plugin.Plugin
import org.maxgamer.quickshop.api.localization.text.postprocessor.PostProcessor
import java.lang.reflect.Method
import java.util.logging.Level

class PlaceHolderApiProcessor : PostProcessor {
    private data class Binding(val plugin: Plugin, val method: Method?)

    @Volatile
    private var binding: Binding? = null

    override fun process(text: String, sender: CommandSender?, vararg args: Any?): String {
        if (sender !is OfflinePlayer) return text
        val plugin = Bukkit.getPluginManager().getPlugin("PlaceholderAPI") ?: return text
        if (!plugin.isEnabled) return text
        val method = resolve(plugin).method ?: return text
        return try {
            method.invoke(null, sender, text) as String
        } catch (exception: ReflectiveOperationException) {
            plugin.logger.log(Level.WARNING, "Could not apply QuickShop placeholders", exception)
            text
        }
    }

    @Synchronized
    private fun resolve(plugin: Plugin): Binding {
        binding?.let { if (it.plugin === plugin) return it }
        val method = try {
            Class.forName("me.clip.placeholderapi.PlaceholderAPI", false, plugin.javaClass.classLoader)
                .getMethod("setPlaceholders", OfflinePlayer::class.java, String::class.java)
        } catch (exception: ReflectiveOperationException) {
            plugin.logger.log(Level.WARNING, "Could not load the PlaceholderAPI text expansion method", exception)
            null
        }
        return Binding(plugin, method).also { binding = it }
    }
}
