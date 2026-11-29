/*
 * This file is a part of project QuickShop, the name is OwnerThreads.kt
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

package org.maxgamer.quickshop.shop.trade

import org.bukkit.Bukkit
import org.bukkit.Location
import org.bukkit.entity.Player
import org.bukkit.plugin.Plugin
import java.util.UUID
import java.util.function.Consumer
import java.util.logging.Level

/**
 * 段階的な処理を、対象を所有するスレッドで実行する。
 *
 * 既に所有スレッド上ならその場で実行する（Paper ではすべてメインスレッドなので、従来どおり同期的に進む）。
 * そうでなければ Folia のスケジューラへ渡す。実行時点でプラグインが無効なら何もしない。
 */
object OwnerThreads {
    /**
     * [location] を所有するリージョンで [task] を実行する。ワールドが読み込まれていない・スケジュールできない場合は [unavailable]。
     */
    @JvmStatic
    fun atLocation(plugin: Plugin, location: Location, task: Runnable, unavailable: Runnable) {
        if (!plugin.isEnabled || !location.isWorldLoaded) {
            unavailable.run()
            return
        }
        if (Bukkit.isOwnedByCurrentRegion(location)) {
            task.run()
            return
        }
        try {
            Bukkit.getRegionScheduler().run(plugin, location) { if (plugin.isEnabled) task.run() else unavailable.run() }
        } catch (failure: RuntimeException) {
            plugin.logger.log(Level.WARNING, "Could not schedule a task at $location", failure)
            unavailable.run()
        }
    }

    /**
     * プレイヤー [playerId] を所有するスレッド（EntityScheduler）で [task] を実行する。
     * オフライン・切断済み（retired）なら [gone]。再参加していれば新しいプレイヤーの実体で実行する。
     */
    @JvmStatic
    fun forPlayer(plugin: Plugin, playerId: UUID, task: Consumer<Player>, gone: Runnable) {
        if (!plugin.isEnabled) return
        val player = Bukkit.getPlayer(playerId)
        if (player == null) {
            gone.run()
            return
        }
        if (Bukkit.isOwnedByCurrentRegion(player)) {
            task.accept(player)
            return
        }
        val scheduled = try {
            player.scheduler.run(plugin, { if (plugin.isEnabled) task.accept(player) }, { if (plugin.isEnabled) gone.run() })
        } catch (failure: RuntimeException) {
            plugin.logger.log(Level.WARNING, "Could not schedule a task for player $playerId", failure)
            null
        }
        // null は既に実体が取り除かれている（retired コールバックも呼ばれない）
        if (scheduled == null) gone.run()
    }
}
