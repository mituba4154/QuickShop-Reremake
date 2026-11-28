/*
 * This file is a part of project QuickShop, the name is CalendarWatcher.kt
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

package org.maxgamer.quickshop.watcher

import io.papermc.paper.threadedregions.scheduler.ScheduledTask
import org.bukkit.Bukkit
import org.bukkit.configuration.file.YamlConfiguration
import org.maxgamer.quickshop.QuickShop
import org.maxgamer.quickshop.api.event.CalendarEvent
import org.maxgamer.quickshop.util.Util
import java.io.File
import java.io.IOException
import java.util.Calendar
import java.util.concurrent.TimeUnit
import java.util.logging.Level

/**
 * CalendarWatcher check-call calendar events related stuffs
 *
 * 時刻の判定とキャッシュ保存は非同期で行い、イベントだけをグローバルリージョンで発火する。
 *
 * @author Ghost_chu
 */
class CalendarWatcher(private val plugin: QuickShop) : Runnable {
    val calendarFile = File(Util.getCacheFolder(), "calendar.cache")
    val configuration: YamlConfiguration
    private var task: ScheduledTask? = null

    init {
        if (!calendarFile.exists()) {
            try {
                calendarFile.createNewFile()
            } catch (exception: IOException) {
                plugin.logger.log(Level.WARNING, "Cannot create calendar cache file at ${calendarFile.absolutePath}, scheduled tasks may cannot or execute wrongly!", exception)
            }
        }
        configuration = YamlConfiguration.loadConfiguration(calendarFile)
    }

    fun start() {
        task = Bukkit.getAsyncScheduler().runAtFixedRate(plugin, { run() }, 1, 1, TimeUnit.SECONDS)
    }

    @Synchronized
    fun stop() {
        task?.cancel()
        task = null
        save()
    }

    fun getAndUpdate(): CalendarEvent.CalendarTriggerType {
        val calendar = Calendar.getInstance()
        var type = CalendarEvent.CalendarTriggerType.NOTHING_CHANGED
        // 小さい単位から順に判定し、変化した最大の単位を返す
        for (field in FIELDS) {
            val now = calendar.get(field.calendarField)
            if (now != configuration.getInt(field.key)) type = field.trigger
            configuration.set(field.key, now)
        }
        // 時単位以上の変化があったときだけ保存する
        if (type.ordinal >= CalendarEvent.CalendarTriggerType.HOUR.ordinal) save()
        return type
    }

    fun save() {
        try {
            configuration.save(calendarFile)
        } catch (exception: IOException) {
            plugin.logger.log(Level.WARNING, "Cannot save calendar cache file at ${calendarFile.absolutePath}, scheduled tasks may cannot or execute wrongly!", exception)
        }
    }

    /**
     * The action to be performed by this timer task.
     */
    @Synchronized
    override fun run() {
        val current = task
        if (current == null || current.isCancelled || !plugin.isEnabled) return
        val type = getAndUpdate()
        Bukkit.getGlobalRegionScheduler().run(plugin) { CalendarEvent(type).callEvent() }
    }

    private class Field(val key: String, val calendarField: Int, val trigger: CalendarEvent.CalendarTriggerType)

    private companion object {
        val FIELDS = listOf(
            Field("second", Calendar.SECOND, CalendarEvent.CalendarTriggerType.SECOND),
            Field("minute", Calendar.MINUTE, CalendarEvent.CalendarTriggerType.MINUTE),
            Field("hour", Calendar.HOUR_OF_DAY, CalendarEvent.CalendarTriggerType.HOUR),
            Field("day", Calendar.DAY_OF_MONTH, CalendarEvent.CalendarTriggerType.DAY),
            Field("week", Calendar.WEEK_OF_MONTH, CalendarEvent.CalendarTriggerType.WEEK),
            Field("month", Calendar.MONTH, CalendarEvent.CalendarTriggerType.MONTH),
            Field("year", Calendar.YEAR, CalendarEvent.CalendarTriggerType.YEAR)
        )
    }
}
