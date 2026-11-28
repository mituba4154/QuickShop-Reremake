// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) QuickShop-Reremake contributors

package org.maxgamer.quickshop.ui

import net.kyori.adventure.text.Component
import org.bukkit.entity.Player
import org.bukkit.inventory.ItemStack

internal data class ShopScreen(
    val id: String,
    val title: Component,
    val details: List<Component> = emptyList(),
    val input: ShopInput? = null,
    val actions: List<ShopButton>
)

internal data class ShopButton(
    val id: String,
    val label: Component,
    val item: ItemStack? = null,
    val tooltip: Component? = null,
    val enabled: Boolean = true,
    val requiresInput: Boolean = false
)

internal data class ShopInput(val label: Component, val default: String, val maxLength: Int)

internal interface ShopInventoryRenderer {
    fun open(
        player: Player,
        screen: ShopScreen,
        isCurrent: () -> Boolean,
        submit: (String, String) -> Boolean,
        cancel: () -> Unit,
        failed: (Throwable?) -> Unit
    )

    fun close()
}
