// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) QuickShop-Reremake contributors

package org.maxgamer.quickshop.ui

import net.kyori.adventure.text.Component
import org.bukkit.Bukkit
import org.bukkit.Material
import org.bukkit.entity.Player
import org.bukkit.event.EventHandler
import org.bukkit.event.EventPriority
import org.bukkit.event.Listener
import org.bukkit.event.inventory.ClickType
import org.bukkit.event.inventory.InventoryClickEvent
import org.bukkit.event.inventory.InventoryCloseEvent
import org.bukkit.event.inventory.InventoryDragEvent
import org.bukkit.event.inventory.InventoryOpenEvent
import org.bukkit.event.player.PlayerQuitEvent
import org.bukkit.event.player.PlayerChangedWorldEvent
import org.bukkit.event.entity.PlayerDeathEvent
import org.bukkit.inventory.Inventory
import org.bukkit.inventory.InventoryHolder
import org.bukkit.inventory.ItemStack
import org.maxgamer.quickshop.QuickShop
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicBoolean

internal class PaperShopInventory(private val plugin: QuickShop) : ShopInventoryRenderer, Listener {
    private val viewing = ConcurrentHashMap<UUID, Session>()
    private val entering = ConcurrentHashMap<UUID, InputRequest>()

    override fun open(player: Player, screen: ShopScreen, isCurrent: () -> Boolean, submit: (String, String) -> Boolean,
                      cancel: () -> Unit, failed: (Throwable?) -> Unit) {
        entering.remove(player.uniqueId)?.session?.cancel?.invoke()
        val session = Session(player.uniqueId, screen, isCurrent, submit, cancel)
        if (!show(player, session)) failed(null)
    }

    private fun show(player: Player, session: Session): Boolean {
        if (!session.isCurrent()) return false
        val screen = session.screen
        val inputSlot = if (screen.input == null) -1 else screen.actions.size
        val detailsSlot = screen.actions.size + if (screen.input == null) 0 else 1
        val size = ((detailsSlot + 9) / 9 * 9).coerceIn(9, 54)
        val holder = ScreenHolder(session)
        val inventory = Bukkit.createInventory(holder, size, screen.title)
        holder.view = inventory
        screen.actions.forEachIndexed { index, button ->
            inventory.setItem(index, icon(button.item, button.label, listOfNotNull(button.tooltip),
                if (button.enabled) Material.PAPER else Material.BARRIER))
        }
        val input = screen.input
        if (input != null) {
            val label = if (session.input.isEmpty()) input.label
                else input.label.append(Component.text(" [${session.input}]"))
            inventory.setItem(inputSlot, icon(null, label, emptyList(), Material.NAME_TAG))
        }
        if (screen.details.isNotEmpty()) {
            inventory.setItem(detailsSlot, icon(null, screen.title, screen.details, Material.BOOK))
        }
        if (player.openInventory(inventory) == null) return false
        viewing[player.uniqueId] = session
        return true
    }

    private fun icon(item: ItemStack?, label: Component,
                     lore: List<Component>, material: Material): ItemStack =
        (item?.clone() ?: ItemStack(material)).apply {
            amount = 1
            editMeta { meta ->
                meta.displayName(label)
                if (lore.isNotEmpty()) meta.lore(lore)
            }
        }

    @EventHandler(priority = EventPriority.HIGHEST)
    fun click(event: InventoryClickEvent) {
        val holder = event.view.topInventory.getHolder(false) as? ScreenHolder ?: return
        val wasCancelled = event.isCancelled
        event.isCancelled = true
        val player = event.whoClicked as? Player ?: return
        val session = holder.session
        if (wasCancelled || !session.isCurrent() || viewing[player.uniqueId] !== session || session.playerId != player.uniqueId
            || event.click !in setOf(ClickType.LEFT, ClickType.RIGHT)) return
        val slot = event.rawSlot
        val button = session.screen.actions.getOrNull(slot)
        val input = session.screen.input
        if (button?.enabled == true) {
            if (button.requiresInput && session.input.isEmpty() && input != null) {
                requestInput(player, holder, input)
            } else {
                player.scheduler.run(plugin, {
                    if (viewing[player.uniqueId] === session && player.openInventory.topInventory.getHolder(false) === holder &&
                        session.submit(button.id, session.input)) {
                        viewing.remove(player.uniqueId, session)
                        if (player.openInventory.topInventory.getHolder(false) === holder) player.closeInventory()
                    }
                }, null)
            }
        } else if (input != null && slot == session.screen.actions.size) {
            requestInput(player, holder, input)
        }
    }

    private fun requestInput(player: Player, holder: ScreenHolder, input: ShopInput) {
        val session = holder.session
        player.scheduler.run(plugin, {
            if (!session.isCurrent() || player.openInventory.topInventory.getHolder(false) !== holder
                || !viewing.remove(player.uniqueId, session)) return@run
            player.closeInventory()
            val request = InputRequest(session, input.maxLength)
            entering[player.uniqueId] = request
            player.sendMessage(input.label)
            plugin.text().of(player, "inventory-ui.chat-input").send()
            player.scheduler.runDelayed(plugin, {
                if (entering.remove(player.uniqueId, request)) session.cancel()
            }, { if (entering.remove(player.uniqueId, request)) session.cancel() }, 20L * 60)
        }, null)
    }

    fun handleChat(player: Player, input: String): Boolean {
        val playerId = player.uniqueId
        val request = entering[playerId] ?: return false
        if (!request.session.isCurrent()) {
            entering.remove(playerId, request)
            return false
        }
        if (!request.received.compareAndSet(false, true)) return true
        player.scheduler.run(plugin, {
            if (!entering.remove(playerId, request)) return@run
            val session = request.session
            if (!session.isCurrent()) return@run
            if (input.equals("cancel", true)) {
                session.cancel()
                return@run
            }
            if (input.length <= request.maxLength && input.none { it.isISOControl() }) {
                session.input = input
            } else {
                plugin.text().of(player, "inventory-ui.argument-required").send()
            }
            if (!show(player, session)) session.cancel()
        }, { if (entering.remove(playerId, request)) request.session.cancel() })
        return true
    }

    @EventHandler(priority = EventPriority.HIGHEST)
    fun drag(event: InventoryDragEvent) {
        if (event.view.topInventory.getHolder(false) is ScreenHolder) event.isCancelled = true
    }

    @EventHandler
    fun closeInventory(event: InventoryCloseEvent) {
        val holder = event.inventory.getHolder(false) as? ScreenHolder ?: return
        if (viewing.remove(event.player.uniqueId, holder.session)) holder.session.cancel()
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    fun openInventory(event: InventoryOpenEvent) {
        entering.remove(event.player.uniqueId)?.session?.cancel?.invoke()
    }

    @EventHandler
    fun quit(event: PlayerQuitEvent) = end(event.player)

    @EventHandler
    fun death(event: PlayerDeathEvent) = end(event.entity)

    @EventHandler
    fun changeWorld(event: PlayerChangedWorldEvent) = end(event.player)

    private fun end(player: Player) {
        entering.remove(player.uniqueId)?.session?.cancel?.invoke()
        val session = viewing.remove(player.uniqueId) ?: return
        session.cancel()
        if ((player.openInventory.topInventory.getHolder(false) as? ScreenHolder)?.session === session) {
            player.closeInventory()
        }
    }

    override fun close() {
        for ((id, session) in viewing) {
            session.cancel()
            val player = Bukkit.getPlayer(id) ?: continue
            if (Bukkit.isOwnedByCurrentRegion(player)) end(player)
        }
        viewing.clear()
        entering.values.forEach { it.session.cancel() }
        entering.clear()
    }

    private class Session(val playerId: UUID, val screen: ShopScreen, val isCurrent: () -> Boolean,
                          val submit: (String, String) -> Boolean, val cancel: () -> Unit) {
        var input: String = screen.input?.default.orEmpty()
    }

    private class InputRequest(val session: Session, val maxLength: Int) {
        val received = AtomicBoolean()
    }

    private class ScreenHolder(val session: Session) : InventoryHolder {
        lateinit var view: Inventory
        override fun getInventory(): Inventory = view
    }
}
