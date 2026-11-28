// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) QuickShop-Reremake contributors

package org.maxgamer.quickshop.ui

import net.kyori.adventure.text.Component
import org.bukkit.entity.Player
import org.bukkit.inventory.ItemStack
import org.bukkit.inventory.meta.Damageable
import org.bukkit.inventory.meta.EnchantmentStorageMeta
import org.maxgamer.quickshop.QuickShop
import org.mituba01.negilib.api.NegiLib
import org.mituba01.negilib.api.NegiLibApiVersion
import org.mituba01.negilib.api.capability.UiCapability
import org.mituba01.negilib.api.interaction.CloseReason
import org.mituba01.negilib.api.interaction.UiInteraction
import org.mituba01.negilib.api.interaction.UiSessionListener
import org.mituba01.negilib.api.model.UiActionElement
import org.mituba01.negilib.api.model.UiDocument
import org.mituba01.negilib.api.model.UiDocumentId
import org.mituba01.negilib.api.model.UiElementId
import org.mituba01.negilib.api.model.UiItemComponents
import org.mituba01.negilib.api.model.UiItemSpec
import org.mituba01.negilib.api.model.UiTextBlock
import org.mituba01.negilib.api.model.UiTextInput
import org.mituba01.negilib.api.renderer.PresentationMode
import org.mituba01.negilib.api.renderer.RenderRequest
import org.mituba01.negilib.api.session.UiSessionId
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicBoolean
import java.util.logging.Level

internal class NegiShopInventory(private val plugin: QuickShop) : ShopInventoryRenderer {
    private val service = NegiLib.service(NegiLibApiVersion.MAJOR, NegiLibApiVersion.MINOR)
        .orElseThrow { IllegalStateException("NegiLib did not register a compatible UI service.") }
    private val documents = ConcurrentHashMap.newKeySet<UiDocumentId>()

    init {
        check(service.serverCapabilities().has(UiCapability.INVENTORY)) {
            "The NegiLib UI service does not support the inventory renderer."
        }
    }

    override fun open(player: Player, screen: ShopScreen, isCurrent: () -> Boolean, submit: (String, String) -> Boolean,
                      cancel: () -> Unit, failed: (Throwable?) -> Unit) {
        val documentId = UiDocumentId.of("quickshop", screen.id)
        documents.add(documentId)
        val builder = UiDocument.builder(documentId, screen.title)
        screen.details.forEach { builder.addBody(UiTextBlock.of(it)) }
        screen.input?.let { builder.addInput(UiTextInput("value", it.label, it.default, it.maxLength, true, null)) }
        val buttons = screen.actions.associateBy { UiElementId.of(it.id.lowercase(java.util.Locale.ROOT)) }
        for ((id, button) in buttons) {
            val element = UiActionElement.builder(id, button.label)
                .enabled(button.enabled).tooltip(button.tooltip ?: Component.empty())
            button.item?.let { element.item(itemIcon(it)) }
            builder.addAction(element.build())
        }
        val document = builder.build()
        val playerId = player.uniqueId
        val ended = AtomicBoolean()
        fun fail(failure: Throwable?) {
            if (ended.compareAndSet(false, true)) failed(failure)
        }
        val listener = object : UiSessionListener {
            override fun onInteraction(interaction: UiInteraction) {
                if (ended.get() || !isCurrent() || interaction.playerId() != playerId || interaction.documentId() != documentId
                    || interaction.revision() != document.revision() || !interaction.interactionType().isPrimary) return
                val button = buttons[interaction.elementId()]?.takeIf { it.enabled } ?: return
                val value = interaction.input("value").orElse("")
                player.scheduler.run(plugin, {
                    if (ended.get() || !isCurrent()) return@run
                    val active = try {
                        service.activeSession(playerId).orElse(null)
                    } catch (failure: RuntimeException) {
                        fail(failure)
                        return@run
                    } catch (failure: LinkageError) {
                        fail(failure)
                        return@run
                    }
                    if (active?.sessionId() != interaction.sessionId() || !active.active()) return@run
                    if (submit(button.id, value) && ended.compareAndSet(false, true)) {
                        try {
                            service.close(interaction.sessionId(), CloseReason.USER)
                        } catch (failure: RuntimeException) {
                            plugin.logger.log(Level.WARNING, "Could not close the completed NegiLib session.", failure)
                        } catch (failure: LinkageError) {
                            plugin.logger.log(Level.WARNING, "Could not close the completed NegiLib session.", failure)
                        }
                    }
                }, cancel)
            }

            override fun onClose(sessionId: UiSessionId, reason: CloseReason) {
                if (reason == CloseReason.ERROR) fail(null)
                else if (ended.compareAndSet(false, true)) cancel()
            }
        }
        val request = RenderRequest.builder(player, document, listener)
            .mode(PresentationMode.INVENTORY)
            .allowFallback(false)
            .build()
        service.open(request).whenComplete { result, failure ->
            if (result?.success != true) fail(failure)
        }
    }

    override fun close() {
        for (document in documents) {
            try {
                service.closeForDocument(document, CloseReason.PLUGIN_DISABLE)
            } catch (failure: RuntimeException) {
                plugin.logger.log(Level.WARNING, "Could not close NegiLib sessions for $document", failure)
            }
        }
    }

    private fun itemIcon(item: ItemStack): UiItemSpec {
        val icon = UiItemSpec.builder(item.type.key.toString()).name(item.displayName())
        val meta = item.itemMeta ?: return icon.build()
        meta.lore()?.let(icon::lore)
        if (meta.hasCustomModelData()) icon.customModelData(meta.customModelData)
        if (meta.hasEnchants() || (meta is EnchantmentStorageMeta && meta.hasStoredEnchants())) icon.glint(true)
        if (meta is Damageable && meta.hasDamage()) {
            icon.components(UiItemComponents.builder().damage(meta.damage).build())
        }
        return icon.build()
    }
}
