// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) QuickShop-Reremake contributors

package org.maxgamer.quickshop.ui

import net.kyori.adventure.text.Component
import net.kyori.adventure.text.serializer.legacy.LegacyComponentSerializer
import org.bukkit.Bukkit
import org.bukkit.entity.Player
import org.bukkit.inventory.ItemStack
import org.bukkit.util.BlockIterator
import org.mituba01.negilib.api.NegiLib
import org.mituba01.negilib.api.NegiLibApiVersion
import org.mituba01.negilib.api.NegiLibService
import org.mituba01.negilib.api.capability.UiCapability
import org.mituba01.negilib.api.interaction.CloseReason
import org.mituba01.negilib.api.interaction.UiInteraction
import org.mituba01.negilib.api.interaction.UiSessionListener
import org.mituba01.negilib.api.model.UiActionElement
import org.mituba01.negilib.api.model.UiDocument
import org.mituba01.negilib.api.model.UiDocumentId
import org.mituba01.negilib.api.model.UiElementId
import org.mituba01.negilib.api.model.UiItemSpec
import org.mituba01.negilib.api.model.UiTextBlock
import org.mituba01.negilib.api.model.UiTextInput
import org.mituba01.negilib.api.renderer.PresentationMode
import org.mituba01.negilib.api.renderer.RenderRequest
import org.mituba01.negilib.api.session.UiSessionId
import org.maxgamer.quickshop.QuickShop
import org.maxgamer.quickshop.api.shop.Shop
import org.maxgamer.quickshop.util.MsgUtil.ControlPanelOption
import org.maxgamer.quickshop.util.Util
import java.util.concurrent.atomic.AtomicBoolean
import java.util.function.BiConsumer
import java.util.function.Consumer
import java.util.logging.Level

object NegiShopInventory {
    private val tradeDocument = UiDocumentId.of("quickshop", "trade")
    private val controlDocument = UiDocumentId.of("quickshop", "control")
    private val createDocument = UiDocumentId.of("quickshop", "create")
    private val confirmAction = UiElementId.of("confirm")
    private val allAction = UiElementId.of("all")
    private val sellingShop = UiElementId.of("selling")
    private val buyingShop = UiElementId.of("buying")
    private const val amountField = "amount"
    private const val priceField = "price"
    private const val argumentField = "argument"
    private val legacyText = LegacyComponentSerializer.legacySection()

    @Volatile
    private var service: NegiLibService? = null

    @JvmStatic
    fun initialize() {
        val provider = NegiLib.service(NegiLibApiVersion.MAJOR, NegiLibApiVersion.MINOR)
            .orElseThrow { IllegalStateException("NegiLib did not register a compatible UI service.") }
        check(provider.serverCapabilities().has(UiCapability.INVENTORY)) {
            "The NegiLib UI service does not support the inventory renderer."
        }
        service = provider
    }

    @JvmStatic
    fun closeSessions(plugin: QuickShop) {
        val provider = service ?: return
        service = null
        for (document in listOf(tradeDocument, createDocument, controlDocument)) {
            try {
                provider.closeForDocument(document, CloseReason.PLUGIN_DISABLE)
            } catch (failure: RuntimeException) {
                plugin.logger.log(Level.WARNING, "Could not close NegiLib sessions for $document", failure)
            }
        }
    }

    @JvmStatic
    fun openTrade(
        plugin: QuickShop,
        player: Player,
        shop: Shop,
        price: String?,
        maximum: Int,
        submit: Consumer<String>,
        cancel: Runnable,
        fallback: Runnable
    ): Boolean {
        val item = shop.item
        val document = UiDocument.builder(tradeDocument, text(plugin, player, "menu.shop-information"))
            .addInput(UiTextInput(amountField, text(plugin, player, "inventory-ui.amount", maximum.toString()),
                "1", 10, true, null))
            .addAction(UiActionElement.builder(confirmAction,
                text(plugin, player, if (shop.isSelling) "inventory-ui.buy" else "inventory-ui.sell"))
                .item(UiItemSpec.builder(item.type.key.toString())
                    .name(item.displayName())
                    .lore(listOf(text(plugin, player, "menu.price-per-stack", Util.getItemStackName(item),
                        price.orEmpty(), item.amount.toString())))
                    .build())
                .build())
            .addAction(UiActionElement.builder(allAction, text(plugin, player, "inventory-ui.all"))
                .enabled(maximum > 0).build())
            .build()
        return open(plugin, player, document, cancel, fallback) { interaction ->
            when (interaction.elementId()) {
                allAction -> {
                    val all = plugin.config.getString("shop.word-for-trade-all-items", "all") ?: "all"
                    if (maximum <= 0) null else Runnable { submit.accept(all) }
                }
                confirmAction -> {
                    val amount = interaction.input(amountField).orElse("").trim().toIntOrNull()
                    if (amount == null || amount <= 0) {
                        reportInvalid(plugin, player, "inventory-ui.invalid-amount")
                        null
                    } else {
                        Runnable { submit.accept(amount.toString()) }
                    }
                }
                else -> null
            }
        }
    }

    @JvmStatic
    fun openCreation(
        plugin: QuickShop,
        player: Player,
        shopItem: ItemStack,
        selectType: Boolean,
        canCreateBuyingShop: Boolean,
        presetPrice: String?,
        submit: BiConsumer<String, String>,
        cancel: Runnable,
        fallback: Runnable
    ): Boolean {
        val document = UiDocument.builder(createDocument, text(plugin, player, "inventory-ui.create"))
            .addInput(UiTextInput(priceField, text(plugin, player, "inventory-ui.price"),
                presetPrice.orEmpty(), 32, true, null))
        val item = UiItemSpec.builder(shopItem.type.key.toString()).name(shopItem.displayName()).build()
        val sellingLabel = if (selectType) "inventory-ui.create-selling" else "inventory-ui.create"
        document.addAction(UiActionElement.builder(sellingShop, text(plugin, player, sellingLabel)).item(item).build())
        if (selectType && canCreateBuyingShop) {
            document.addAction(UiActionElement.builder(buyingShop, text(plugin, player, "inventory-ui.create-buying"))
                .item(item).build())
        }
        return open(plugin, player, document.build(), cancel, fallback) { interaction ->
            val type = when (interaction.elementId()) {
                sellingShop -> "SELL"
                buyingShop -> if (selectType && canCreateBuyingShop) "BUY" else null
                else -> null
            }
            if (type == null) {
                null
            } else {
                val value = interaction.input(priceField).orElse("").trim()
                val price = value.toDoubleOrNull()
                if (price == null || !price.isFinite() || price < 0) {
                    reportInvalid(plugin, player, "inventory-ui.invalid-price")
                    null
                } else {
                    Runnable { submit.accept(type, value) }
                }
            }
        }
    }

    @JvmStatic
    fun openControls(
        plugin: QuickShop,
        player: Player,
        shop: Shop,
        title: String,
        options: List<ControlPanelOption>,
        fallback: Runnable
    ): Boolean {
        if (!canManage(player, shop)) return false
        val document = UiDocument.builder(controlDocument, legacyText.deserialize(title))
        val byId = mutableMapOf<UiElementId, ControlPanelOption>()
        for ((index, option) in options.withIndex()) {
            val label = legacyText.deserialize(option.label())
            val command = option.command()
            if (command == null) {
                document.addBody(UiTextBlock.of(label))
                continue
            }
            val id = UiElementId.of("option-$index")
            byId[id] = option
            document.addAction(UiActionElement.builder(id, label)
                .tooltip(legacyText.deserialize(option.tooltip())).build())
        }
        if (byId.isEmpty()) return false
        if (byId.values.any { it.requiresInput() }) {
            document.addInput(UiTextInput(argumentField, text(plugin, player, "inventory-ui.argument"),
                "", 120, true, null))
        }
        val location = shop.location.clone()
        return open(plugin, player, document.build(), Runnable {}, fallback) { interaction ->
            val option = byId[interaction.elementId()] ?: return@open null
            val argument = if (option.requiresInput()) interaction.input(argumentField).orElse("").trim() else ""
            if (option.requiresInput() && (argument.isEmpty() || argument.length > 120 || argument.any { it.isISOControl() })) {
                reportInvalid(plugin, player, "inventory-ui.argument-required")
                return@open null
            }

            Runnable {
                if (!canManage(player, shop) || shop.isDeleted || !shop.isLoaded || !location.isWorldLoaded
                    || player.world != location.world || player.location.distanceSquared(location) > 25
                    || !Bukkit.isOwnedByCurrentRegion(location) || plugin.shopManager.getShop(location) !== shop
                ) {
                    plugin.text().of(player, "shop-has-changed").send()
                    return@Runnable
                }
                if (option.requiresInput() && targetShop(plugin, player) !== shop) {
                    plugin.text().of(player, "not-looking-at-shop").send()
                    return@Runnable
                }
                val command = option.command().removePrefix("/qs ").trim()
                player.performCommand("quickshop:qs " + if (argument.isEmpty()) command else "$command $argument")
            }
        }
    }

    private fun canManage(player: Player, shop: Shop): Boolean {
        val permission = QuickShop.getPermissionManager()
        return shop.owner == player.uniqueId || permission.hasPermission(player, "quickshop.other.control")
    }

    private fun targetShop(plugin: QuickShop, player: Player): Shop? {
        val blocks = BlockIterator(player, 10)
        while (blocks.hasNext()) {
            val block = blocks.next()
            if (!Bukkit.isOwnedByCurrentRegion(block)) return null
            val shop = plugin.shopManager.getShop(block.location)
            if (shop != null) return shop
        }
        return null
    }

    private fun open(
        plugin: QuickShop,
        player: Player,
        document: UiDocument,
        cancel: Runnable,
        fallback: Runnable,
        operation: (UiInteraction) -> Runnable?
    ): Boolean {
        val service = service ?: return false
        val playerId = player.uniqueId
        val resolved = AtomicBoolean()
        val listener = object : UiSessionListener {
            override fun onInteraction(interaction: UiInteraction) {
                if (interaction.playerId() != playerId || interaction.documentId() != document.id()
                    || interaction.revision() != document.revision() || !interaction.interactionType().isPrimary
                ) return
                val session = service.session(interaction.sessionId()).orElse(null) ?: return
                if (!session.active() || session.playerId() != playerId || session.documentId() != document.id()
                    || session.revision() != document.revision()
                ) return
                val action = operation(interaction) ?: return
                if (!resolved.compareAndSet(false, true)) return
                player.scheduler.run(plugin, {
                    service.close(interaction.sessionId(), CloseReason.USER)
                    action.run()
                }, cancel)
            }

            override fun onClose(sessionId: UiSessionId, reason: CloseReason) {
                if (reason != CloseReason.ERROR && resolved.compareAndSet(false, true)) cancel.run()
            }
        }
        val request = RenderRequest.builder(player, document, listener)
            .mode(PresentationMode.INVENTORY)
            .allowFallback(false)
            .build()
        try {
            service.open(request).whenComplete { result, failure ->
                if (failure != null) plugin.logger.log(Level.WARNING, "Could not open the NegiLib shop inventory", failure)
                if (result?.success != true && resolved.compareAndSet(false, true)) {
                    player.scheduler.run(plugin, { fallback.run() }, cancel)
                }
            }
        } catch (exception: RuntimeException) {
            plugin.logger.log(Level.WARNING, "Could not open the NegiLib shop inventory", exception)
            return false
        }
        return true
    }

    private fun reportInvalid(plugin: QuickShop, player: Player, key: String) {
        player.scheduler.run(plugin, { plugin.text().of(player, key).send() }, null)
    }

    private fun text(plugin: QuickShop, player: Player, key: String, vararg arguments: String): Component =
        legacyText.deserialize(plugin.text().of(player, key, *arguments).forLocale())
}
