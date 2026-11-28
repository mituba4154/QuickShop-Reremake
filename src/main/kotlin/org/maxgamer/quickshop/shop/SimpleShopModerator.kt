/*
 * This file is a part of project QuickShop, the name is SimpleShopModerator.kt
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

package org.maxgamer.quickshop.shop

import com.google.gson.JsonSyntaxException
import org.maxgamer.quickshop.api.shop.ShopModerator
import org.maxgamer.quickshop.util.JsonUtil
import java.util.UUID

/**
 * Contains shop's moderators infomations, owner, staffs etc.
 * You must save the ContainerShop after modify this
 *
 * DB には Gson で `owner` と `staffs` を保存するため、フィールド名を変えないこと。
 */
class SimpleShopModerator : ShopModerator, Cloneable {
    // Gson で欠けたデータを読んだ場合のみ null になる
    private var owner: UUID? = null
    private var staffs: MutableList<UUID> = ArrayList()

    /** Gson 用 */
    constructor()

    /**
     * Shop moderators, inlucding owner, and empty staffs.
     *
     * @param owner The owner
     */
    constructor(owner: UUID) {
        this.owner = owner
    }

    /**
     * Shop moderators, inlucding owner, staffs.
     *
     * @param owner  The owner
     * @param staffs The staffs
     */
    constructor(owner: UUID, staffs: MutableList<UUID>) {
        this.owner = owner
        this.staffs = staffs
    }

    /** 保存データに所有者が含まれていたか */
    internal val hasOwner: Boolean
        get() = owner != null

    override fun addStaff(player: UUID): Boolean {
        if (player in staffs) return false
        staffs.add(player)
        return true
    }

    override fun clearStaffs() {
        staffs.clear()
    }

    @Suppress("MethodDoesntCallSuperMethod")
    override fun clone(): SimpleShopModerator = SimpleShopModerator().also {
        it.owner = owner
        it.staffs = staffs
    }

    override fun toString(): String = serialize(this)

    override fun delStaff(player: UUID): Boolean = staffs.remove(player)

    override fun isModerator(player: UUID): Boolean = isOwner(player) || isStaff(player)

    override fun isOwner(player: UUID): Boolean = player == owner

    override fun isStaff(player: UUID): Boolean = player in staffs

    override fun getOwner(): UUID = checkNotNull(owner) { "The shop moderator data has no owner" }

    override fun setOwner(player: UUID) {
        owner = player
    }

    override fun getStaffs(): MutableList<UUID> = staffs

    override fun setStaffs(players: List<UUID>) {
        // 既存実装と同じく受け取ったリストをそのまま保持する
        @Suppress("UNCHECKED_CAST")
        staffs = players as MutableList<UUID>
    }

    override fun equals(other: Any?): Boolean =
        this === other || (other is SimpleShopModerator && owner == other.owner && staffs == other.staffs)

    override fun hashCode(): Int = 31 * (owner?.hashCode() ?: 0) + staffs.hashCode()

    companion object {
        @JvmStatic
        @Throws(JsonSyntaxException::class)
        fun deserialize(serilized: String): ShopModerator =
            JsonUtil.regular().fromJson(serilized, SimpleShopModerator::class.java)

        @JvmStatic
        fun serialize(shopModerator: ShopModerator): String =
            JsonUtil.getGson().toJson(shopModerator as SimpleShopModerator)
    }
}
