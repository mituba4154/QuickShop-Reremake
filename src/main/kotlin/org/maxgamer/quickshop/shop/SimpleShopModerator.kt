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
import com.google.gson.annotations.SerializedName
import org.maxgamer.quickshop.api.shop.ShopModerator
import org.maxgamer.quickshop.util.JsonUtil
import java.util.UUID

/**
 * Contains shop's moderators infomations, owner, staffs etc.
 * You must save the ContainerShop after modify this
 *
 * DB には Gson で `owner` と `staffs` を保存するため、@SerializedName のキー名を変えないこと。
 */
class SimpleShopModerator : ShopModerator, Cloneable {
    // Gson で欠けたデータを読んだ場合のみ null になる。保存形式のキー名は owner / staffs のまま
    @SerializedName("owner")
    @Volatile
    private var ownerId: UUID? = null

    @SerializedName("staffs")
    private var staffList: MutableList<UUID> = ArrayList()

    /** Gson 用 */
    constructor()

    /**
     * Shop moderators, inlucding owner, and empty staffs.
     *
     * @param owner The owner
     */
    constructor(owner: UUID) {
        this.ownerId = owner
    }

    /**
     * Shop moderators, inlucding owner, staffs.
     *
     * @param owner  The owner
     * @param staffs The staffs
     */
    constructor(owner: UUID, staffs: MutableList<UUID>) {
        this.ownerId = owner
        this.staffList = staffs
    }

    /** 保存データに所有者が含まれていたか */
    internal val hasOwner: Boolean
        get() = ownerId != null

    override fun addStaff(player: UUID): Boolean {
        if (player in staffList) return false
        staffList.add(player)
        return true
    }

    override fun clearStaffs() {
        staffList.clear()
    }

    @Suppress("MethodDoesntCallSuperMethod")
    override fun clone(): SimpleShopModerator = SimpleShopModerator().also {
        it.ownerId = ownerId
        it.staffList = staffList
    }

    override fun toString(): String = serialize(this)

    override fun delStaff(player: UUID): Boolean = staffList.remove(player)

    override fun isModerator(player: UUID): Boolean = isOwner(player) || isStaff(player)

    override fun isOwner(player: UUID): Boolean = player == ownerId

    override fun isStaff(player: UUID): Boolean = player in staffList

    override var owner: UUID
        get() = checkNotNull(ownerId) { "The shop moderator data has no owner" }
        set(player) {
            ownerId = player
        }

    override var staffs: List<UUID>
        get() = staffList
        set(players) {
            // 既存実装と同じく受け取ったリストをそのまま保持する
            staffList = players as MutableList<UUID>
        }

    override fun equals(other: Any?): Boolean =
        this === other || (other is SimpleShopModerator && ownerId == other.ownerId && staffList == other.staffList)

    override fun hashCode(): Int = 31 * (ownerId?.hashCode() ?: 0) + staffList.hashCode()

    companion object {
        @JvmStatic
        @Throws(JsonSyntaxException::class)
        fun deserialize(serilized: String): ShopModerator =
            // 整数配列で保存された UUID（Adventure 5 の Gson 設定で書かれたデータ）も読めるよう、互換アダプター付きで読む
            JsonUtil.getGson().fromJson(serilized, SimpleShopModerator::class.java)

        @JvmStatic
        fun serialize(shopModerator: ShopModerator): String =
            JsonUtil.getGson().toJson(shopModerator as SimpleShopModerator)
    }
}
