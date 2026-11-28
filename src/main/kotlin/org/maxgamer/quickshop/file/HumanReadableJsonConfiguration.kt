/*
 * This file is a part of project QuickShop, the name is HumanReadableJsonConfiguration.kt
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

package org.maxgamer.quickshop.file

import com.dumptruckman.bukkit.configuration.json.JsonConfiguration
import com.dumptruckman.bukkit.configuration.util.SerializationHelper
import org.bukkit.configuration.InvalidConfigurationException
import org.maxgamer.quickshop.util.JsonUtil
import java.io.File
import java.io.IOException
import java.io.InputStreamReader
import java.util.logging.Level
import java.util.logging.Logger

/** 整形して保存する JsonConfiguration */
class HumanReadableJsonConfiguration : JsonConfiguration() {
    override fun saveToString(): String =
        JsonUtil.prettyPrinting().toJson(SerializationHelper.serialize(getValues(false)))

    companion object {
        private val logger = Logger.getLogger(HumanReadableJsonConfiguration::class.java.name)

        @JvmStatic
        fun loadConfiguration(file: File): HumanReadableJsonConfiguration {
            val configuration = HumanReadableJsonConfiguration()
            try {
                if (!file.exists()) {
                    file.createNewFile()
                }
                configuration.load(file)
            } catch (e: IOException) {
                logger.log(Level.SEVERE, "Cannot load json file $file", e)
            } catch (e: InvalidConfigurationException) {
                logger.log(Level.SEVERE, "Cannot load json file $file", e)
            }
            return configuration
        }

        @JvmStatic
        fun loadConfiguration(inputStreamReader: InputStreamReader): HumanReadableJsonConfiguration {
            val configuration = HumanReadableJsonConfiguration()
            try {
                configuration.load(inputStreamReader)
            } catch (e: IOException) {
                logger.log(Level.SEVERE, "Cannot load original language file", e)
            } catch (e: InvalidConfigurationException) {
                logger.log(Level.SEVERE, "Cannot load original language file", e)
            }
            return configuration
        }
    }
}
