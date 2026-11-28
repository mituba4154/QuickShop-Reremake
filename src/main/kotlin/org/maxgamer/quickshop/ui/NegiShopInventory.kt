// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) QuickShop-Reremake contributors

package org.maxgamer.quickshop.ui

import net.kyori.adventure.text.Component
import net.kyori.adventure.text.serializer.legacy.LegacyComponentSerializer
import org.bukkit.entity.Player
import org.mituba01.negilib.api.NegiLib
import org.mituba01.negilib.api.interaction.CloseReason
import org.mituba01.negilib.api.interaction.UiInteraction
import org.mituba01.negilib.api.interaction.UiSessionListener
import org.mituba01.negilib.api.model.UiActionElement
import org.mituba01.negilib.api.model.UiDocument
import org.mituba01.negilib.api.model.UiDocumentId
import org.mituba01.negilib.api.model.UiElementId
import org.mituba01.negilib.api.model.UiItemSpec
import org.mituba01.negilib.api.model.UiTextInput
import org.mituba01.negilib.api.renderer.PresentationMode
import org.mituba01.negilib.api.renderer.RenderRequest
import org.mituba01.negilib.api.session.UiSessionId
import org.maxgamer.quickshop.QuickShop
import org.maxgamer.quickshop.api.shop.Shop
import org.maxgamer.quickshop.util.MsgUtil
import java.util.concurrent.atomic.AtomicBoolean
import java.util.function.Consumer
import java.util.logging.Level

object NegiShopInventory {
    private val tradeDocument = UiDocumentId.of("quickshop", "trade")
    private val confirmAction = UiElementId.of("confirm")
    private val amountField = "amount"
    private val legacyText = LegacyComponentSerializer.legacySection()

    @JvmStatic
    fun isAvailable(): Boolean = NegiLib.service(1, 0).isPresent

    @JvmStatic
    fun closeTradeSessions() {
        NegiLib.service(1, 0).ifPresent { it.closeForDocument(tradeDocument, CloseReason.PLUGIN_DISABLE) }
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
        val service = NegiLib.service(1, 0).orElse(null) ?: return false
        val playerId = player.uniqueId
        val item = shop.item
        val document = UiDocument.builder(tradeDocument, text(plugin, player, "menu.shop-information"))
            .addInput(UiTextInput(amountField, text(plugin, player, "inventory-ui.amount", maximum.toString()),
                "1", 10, true, null))
            .addAction(UiActionElement.builder(confirmAction,
                text(plugin, player, if (shop.isSelling) "inventory-ui.buy" else "inventory-ui.sell"))
                .item(UiItemSpec.builder(item.type.key.toString())
                    .name(item.displayName())
                    .lore(listOf(text(plugin, player, "menu.price-per-stack", MsgUtil.getTranslateText(item),
                        price.orEmpty(), item.amount.toString())))
                    .build())
                .build())
            .build()

        val resolved = AtomicBoolean()
        val listener = object : UiSessionListener {
            override fun onInteraction(interaction: UiInteraction) {
                if (interaction.playerId() != playerId || interaction.documentId() != document.id()
                    || interaction.revision() != document.revision() || interaction.elementId() != confirmAction
                    || !interaction.interactionType().isPrimary
                ) return
                val session = service.session(interaction.sessionId()).orElse(null) ?: return
                if (!session.active() || session.playerId() != playerId || session.documentId() != document.id()
                    || session.revision() != document.revision()
                ) return
                val amount = interaction.input(amountField).orElse("").trim().toIntOrNull()
                if (amount == null || amount <= 0) {
                    player.scheduler.run(plugin, {
                        plugin.text().of(player, "inventory-ui.invalid-amount").send()
                    }, null)
                    return
                }
                if (!resolved.compareAndSet(false, true)) return
                player.scheduler.run(plugin, {
                    service.close(interaction.sessionId(), CloseReason.USER)
                    submit.accept(amount.toString())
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

    private fun text(plugin: QuickShop, player: Player, key: String, vararg arguments: String): Component =
        legacyText.deserialize(plugin.text().of(player, key, *arguments).forLocale().replace('&', '§'))
}
