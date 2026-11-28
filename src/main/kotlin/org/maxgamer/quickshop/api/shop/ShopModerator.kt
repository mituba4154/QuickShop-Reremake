/*
 * This file is a part of project QuickShop, the name is ShopModerator.kt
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

package org.maxgamer.quickshop.api.shop

import com.google.gson.JsonSyntaxException
import org.maxgamer.quickshop.util.JsonUtil
import java.util.UUID

/**
 * Contains shop's moderators infomations, owner, staffs etc.
 * You must save the ContainerShop after modify this
 */
interface ShopModerator {
    /**
     * Add moderators staff to staff list
     *
     * @param player New staff
     * @return Success
     */
    fun addStaff(player: UUID): Boolean

    /**
     * Remove all staffs
     */
    fun clearStaffs()

    fun clone(): ShopModerator

    override fun toString(): String

    /**
     * Remove moderators staff from staff list
     *
     * @param player Staff
     * @return Success
     */
    fun delStaff(player: UUID): Boolean

    /**
     * Get a player is or not moderators
     *
     * @param player Player
     * @return yes or no, return true when it is staff or owner
     */
    fun isModerator(player: UUID): Boolean

    /**
     * Get a player is or not moderators owner
     *
     * @param player Player
     * @return yes or no
     */
    fun isOwner(player: UUID): Boolean

    /**
     * Get a player is or not moderators a staff
     *
     * @param player Player
     * @return yes or no
     */
    fun isStaff(player: UUID): Boolean

    /**
     * Moderators owner (Shop Owner).
     */
    var owner: UUID

    /**
     * Moderators staffs list
     */
    var staffs: List<UUID>

    companion object {
        /**
         * Deserialize a ShopModerator using Gson
         *
         * @param serilized ShopModerator object serilized Json String
         * @return Json String
         * @throws JsonSyntaxException incorrect json string
         */
        @JvmStatic
        @Throws(JsonSyntaxException::class)
        fun deserialize(serilized: String): ShopModerator =
            JsonUtil.getGson().fromJson(serilized, ShopModerator::class.java)

        /**
         * Serialize a ShopModerator using Gson
         *
         * @param shopModerator ShopModerator object
         * @return Json String
         */
        @JvmStatic
        fun serialize(shopModerator: ShopModerator): String = JsonUtil.getGson().toJson(shopModerator)
    }
}
