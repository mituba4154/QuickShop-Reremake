// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) QuickShop-Reremake contributors

package org.maxgamer.quickshop.ui

import net.kyori.adventure.text.Component
import net.kyori.adventure.text.serializer.legacy.LegacyComponentSerializer
import org.bukkit.Bukkit
import org.bukkit.entity.Player
import org.bukkit.inventory.ItemFlag
import org.bukkit.inventory.ItemStack
import org.bukkit.inventory.meta.EnchantmentStorageMeta
import org.bukkit.inventory.meta.PotionMeta
import org.bukkit.util.BlockIterator
import org.maxgamer.quickshop.QuickShop
import org.maxgamer.quickshop.api.shop.Shop
import org.maxgamer.quickshop.util.MsgUtil
import org.maxgamer.quickshop.util.RomanNumber
import org.maxgamer.quickshop.util.Util
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import java.util.function.BiConsumer
import java.util.function.Consumer
import java.util.logging.Level

internal class ShopInventory(private val plugin: QuickShop) {
    private val legacy = LegacyComponentSerializer.legacySection()
    private val paper = PaperShopInventory(plugin)
    private val sessions = ConcurrentHashMap<UUID, Runnable>()
    @Volatile
    private var negi: ShopInventoryRenderer? = null

    fun initialize() {
        val plugins = Bukkit.getPluginManager()
        plugins.registerEvents(paper, plugin)
        val optionalPlugin = plugins.getPlugin("NegiLib")?.takeIf { it.isEnabled } ?: return
        try {
            val registered = Bukkit.getServicesManager().getRegistrations(optionalPlugin).any {
                it.service.name == "org.mituba01.negilib.api.NegiLibService"
            }
            if (!registered) {
                plugin.logger.warning("NegiLib did not register its UI service. Using the Paper inventory.")
                return
            }
            val adapter = Class.forName("org.maxgamer.quickshop.ui.NegiShopInventory", true, javaClass.classLoader)
            negi = adapter.getConstructor(QuickShop::class.java).newInstance(plugin) as ShopInventoryRenderer
            plugin.logger.info("NegiLib inventory UI is ready.")
        } catch (failure: ReflectiveOperationException) {
            plugin.logger.log(Level.WARNING, "NegiLib UI could not be initialized. Using the Paper inventory.",
                (failure as? java.lang.reflect.InvocationTargetException)?.targetException ?: failure)
        } catch (failure: LinkageError) {
            plugin.logger.log(Level.WARNING, "NegiLib UI is incompatible. Using the Paper inventory.", failure)
        }
    }

    fun close() {
        sessions.values.forEach(Runnable::run)
        sessions.clear()
        paper.close()
        try {
            negi?.close()
        } catch (failure: LinkageError) {
            plugin.logger.log(Level.WARNING, "NegiLib sessions could not be closed.", failure)
        }
        negi = null
    }

    fun handleChat(player: Player, input: String): Boolean = paper.handleChat(player, input)

    fun openTrade(player: Player, shop: Shop, price: String?, maximum: Int, available: Int,
                  submit: Consumer<String>, cancel: Runnable) {
        val item = shop.item
        val actionLabel = text(player, if (shop.isSelling) "inventory-ui.buy" else "inventory-ui.sell")
        val priceLine = priceLine(player, item, price)
        val actions = mutableListOf(ShopButton("confirm", actionLabel, item, enabled = maximum > 0, requiresInput = true))
        if (maximum > 0) actions += ShopButton("all", text(player, "inventory-ui.all"))
        val screen = ShopScreen("trade", text(player, "menu.shop-information"),
            productDetails(player, shop, priceLine, available),
            if (maximum > 0) ShopInput(text(player, "inventory-ui.amount", maximum.toString()), "1", 10) else null,
            actions)
        open(player, screen, cancel) { action, input ->
            val amount = if (action == "all") maximum else input.trim().toIntOrNull()
            if (amount == null || amount !in 1..maximum) {
                plugin.text().of(player, "inventory-ui.invalid-amount").send()
                return@open null
            }
            Runnable {
                val confirmation = ShopScreen("confirm-trade", text(player, "inventory-ui.confirm"),
                    listOf(priceLine, text(player, "inventory-ui.selected-quantity", amount.toString())),
                    actions = listOf(ShopButton("confirm", actionLabel, item)))
                open(player, confirmation, cancel) { _, _ -> Runnable { submit.accept(amount.toString()) } }
            }
        }
    }

    fun openCreation(player: Player, item: ItemStack, selectType: Boolean, canCreateBuyingShop: Boolean,
                     presetPrice: String?, submit: BiConsumer<String, String>, cancel: Runnable) {
        val title = text(player, "inventory-ui.create")
        val actions = mutableListOf(ShopButton("SELL", if (selectType) text(player, "inventory-ui.create-selling") else title,
            item, requiresInput = true))
        if (selectType && canCreateBuyingShop) {
            actions += ShopButton("BUY", text(player, "inventory-ui.create-buying"), item, requiresInput = true)
        }
        open(player, ShopScreen("create", title,
            input = ShopInput(text(player, "inventory-ui.price"), presetPrice.orEmpty(), 32), actions = actions), cancel) { type, input ->
            val value = input.trim()
            val price = value.toDoubleOrNull()
            if (price == null || !price.isFinite() || price < 0) {
                plugin.text().of(player, "inventory-ui.invalid-price").send()
                null
            } else {
                Runnable { submit.accept(type, value) }
            }
        }
    }

    fun openControls(player: Player, shop: Shop, title: String, options: List<MsgUtil.ControlPanelOption>) {
        if (!Util.canManageShop(player, shop, "quickshop.other.control")) return
        val location = shop.location.clone()
        val details = options.filter { it.command == null }.map { legacy.deserialize(it.label) }
        val actions = options.withIndex().filter { it.value.command != null }.map { (index, option) ->
            ShopButton("option-$index", legacy.deserialize(option.label),
                tooltip = option.tooltip?.let(legacy::deserialize), requiresInput = option.requiresInput)
        }
        val input = if (actions.any { it.requiresInput }) ShopInput(text(player, "inventory-ui.argument"), "", 120) else null
        open(player, ShopScreen("control", legacy.deserialize(title), details, input, actions), Runnable {}) { action, inputValue ->
            val option = options[action.removePrefix("option-").toInt()]
            val argument = if (option.requiresInput) inputValue.trim() else ""
            if (option.requiresInput && (argument.isEmpty() || argument.length > 120 || argument.any { it.isISOControl() })) {
                plugin.text().of(player, "inventory-ui.argument-required").send()
                return@open null
            }
            val run = Runnable {
                if (!Util.canManageShop(player, shop, "quickshop.other.control") || shop.isDeleted || !shop.isLoaded
                    || !location.isWorldLoaded || player.world != location.world || player.location.distanceSquared(location) > 25
                    || !Bukkit.isOwnedByCurrentRegion(location) || plugin.shopManager.getShop(location) !== shop
                ) {
                    plugin.text().of(player, "shop-has-changed").send()
                    return@Runnable
                }
                if (option.requiresInput && targetShop(player) !== shop) {
                    plugin.text().of(player, "not-looking-at-shop").send()
                    return@Runnable
                }
                val command = option.command.orEmpty().removePrefix("/qs ").trim()
                player.performCommand("quickshop:qs " + if (argument.isEmpty()) command else "$command $argument")
            }
            if (option.command.orEmpty().startsWith("/qs silentremove ")) {
                Runnable {
                    val button = actions.first { it.id == action }
                    open(player, ShopScreen("confirm-remove", text(player, "inventory-ui.confirm"),
                        actions = listOf(button)), Runnable {}) { _, _ -> run }
                }
            } else run
        }
    }

    fun openProduct(player: Player, shop: Shop, price: String?, available: Int) {
        readOnly(player, "product", text(player, "menu.shop-information"), shop.item,
            productDetails(player, shop, priceLine(player, shop.item, price), available))
    }

    fun openPreview(player: Player, item: ItemStack) {
        readOnly(player, "preview", text(player, "menu.preview"), item,
            listOf(Component.text(Util.getItemStackName(item)), text(player, "quickshop-gui-preview")))
    }

    fun openTradeResult(player: Player, item: ItemStack, title: String, lines: List<String>) {
        readOnly(player, "result", legacy.deserialize(title), item, lines.map(legacy::deserialize))
    }

    private fun readOnly(player: Player, id: String, title: Component, item: ItemStack, details: List<Component>) {
        open(player, ShopScreen(id, title, details,
            actions = listOf(ShopButton("dismiss", text(player, "inventory-ui.close"), item))), Runnable {}) { _, _ -> Runnable {} }
    }

    private fun open(player: Player, screen: ShopScreen, cancel: Runnable, action: (String, String) -> Runnable?) {
        val playerId = player.uniqueId
        val token = Runnable { cancel.run() }
        sessions.put(playerId, token)?.run()
        fun cancelCurrent() {
            if (sessions.remove(playerId, token)) token.run()
        }
        fun submit(id: String, input: String): Boolean {
            if (sessions[playerId] !== token || !player.isOnline) return true
            if (screen.actions.none { it.id == id && it.enabled }) return false
            val operation = action(id, input) ?: return false
            if (!sessions.remove(playerId, token)) return true
            operation.run()
            return true
        }
        fun render(renderer: ShopInventoryRenderer, failed: (Throwable?) -> Unit) {
            if (sessions[playerId] !== token || !player.isOnline) return
            try {
                renderer.open(player, screen, { sessions[playerId] === token }, ::submit, ::cancelCurrent, failed)
            } catch (failure: RuntimeException) {
                failed(failure)
            } catch (failure: LinkageError) {
                failed(failure)
            }
        }
        fun paperFallback() = render(paper) { failure ->
            cancelCurrent()
            plugin.logger.log(Level.WARNING, "Could not open QuickShop's Paper inventory.", failure)
            plugin.text().of(player, "inventory-ui.open-failed").send()
        }
        player.scheduler.run(plugin, {
            val optional = negi?.takeIf { Bukkit.getPluginManager().isPluginEnabled("NegiLib") }
            if (optional == null) paperFallback() else render(optional) { failure ->
                if (failure != null) plugin.logger.log(Level.WARNING, "NegiLib rendering failed. Using the Paper inventory.", failure)
                if (!plugin.isEnabled || player.scheduler.run(plugin, { paperFallback() }, ::cancelCurrent) == null) {
                    cancelCurrent()
                }
            }
        }, ::cancelCurrent) ?: cancelCurrent()
    }

    private fun text(player: Player, key: String, vararg arguments: String): Component =
        legacy.deserialize(plugin.text().of(player, key, *arguments).forLocale())

    private fun priceLine(player: Player, item: ItemStack, price: String?): Component =
        text(player, "menu.price-per-stack", Util.getItemStackName(item), price.orEmpty(), item.amount.toString())

    private fun productDetails(player: Player, shop: Shop, price: Component, available: Int): List<Component> {
        val item = shop.item
        val availability = if (available == -1) plugin.text().of(player, "signs.unlimited").forLocale()
            else available.toString()
        val details = mutableListOf(
            text(player, "menu.owner", shop.ownerName()),
            text(player, if (shop.isSelling) "menu.stock" else "menu.space", availability),
            price,
            text(player, if (shop.isSelling) "menu.this-shop-is-selling" else "menu.this-shop-is-buying")
        )
        if (Util.isTool(item.type)) {
            details.add(text(player, "menu.damage-percent-remaining", Util.getToolPercentage(item)))
        }
        val meta = item.itemMeta ?: return details
        if (!(meta.hasItemFlag(ItemFlag.HIDE_ENCHANTS) && plugin.config.getBoolean("respect-item-flag"))) {
            for ((enchantment, level) in meta.enchants) {
                details.add(Component.text("${MsgUtil.getEnchi18n(enchantment)} ${RomanNumber.toRoman(level)}"))
            }
            if (meta is EnchantmentStorageMeta) {
                for ((enchantment, level) in meta.storedEnchants) {
                    details.add(Component.text("${MsgUtil.getEnchi18n(enchantment)} ${RomanNumber.toRoman(level)}"))
                }
            }
        }
        if (meta is PotionMeta) {
            val baseEffect = Util.getBaseEffectType(meta)
            if (baseEffect != null) {
                details.add(Component.text(MsgUtil.getPotioni18n(baseEffect)))
            }
            for (effect in meta.customEffects) {
                val level = effect.amplifier + 1
                details.add(Component.text("${MsgUtil.getPotioni18n(effect.type)} $level"))
            }
        }
        return details
    }

    private fun targetShop(player: Player): Shop? {
        val blocks = BlockIterator(player, 10)
        while (blocks.hasNext()) {
            val block = blocks.next()
            if (!Bukkit.isOwnedByCurrentRegion(block)) return null
            val shop = plugin.shopManager.getShop(block.location)
            if (shop != null) return shop
        }
        return null
    }

}
