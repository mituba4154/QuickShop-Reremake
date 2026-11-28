// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) QuickShop-Reremake contributors

package org.maxgamer.quickshop.api.shop

import org.bukkit.Location

/** ワールド名を含むブロック座標。保存時の x、y、z、world を保持する。 */
data class BlockPosition(val x: Int, val y: Int, val z: Int, val world: String) {
    companion object {
        @JvmStatic
        fun of(location: Location): BlockPosition =
            BlockPosition(location.blockX, location.blockY, location.blockZ, requireNotNull(location.world).name)
    }
}
