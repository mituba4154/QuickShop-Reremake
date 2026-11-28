// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) QuickShop-Reremake contributors

package org.maxgamer.quickshop.ui

import net.kyori.adventure.text.Component
import net.kyori.adventure.text.serializer.legacy.LegacyComponentSerializer
import org.bukkit.Bukkit
import org.bukkit.entity.Player
import org.bukkit.inventory.ItemStack
import org.bukkit.inventory.ItemFlag
import org.bukkit.inventory.meta.Damageable
import org.bukkit.inventory.meta.EnchantmentStorageMeta
import org.bukkit.inventory.meta.PotionMeta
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
import org.maxgamer.quickshop.util.MsgUtil
import org.maxgamer.quickshop.util.MsgUtil.ControlPanelOption
import org.maxgamer.quickshop.util.RomanNumber
import org.maxgamer.quickshop.util.Util
import java.util.concurrent.atomic.AtomicBoolean
import java.util.function.BiConsumer
import java.util.function.Consumer
import java.util.logging.Level

object NegiShopInventory {
    private val tradeDocument = UiDocumentId.of("quickshop", "trade")
    private val productDocument = UiDocumentId.of("quickshop", "product")
    private val resultDocument = UiDocumentId.of("quickshop", "result")
    private val previewDocument = UiDocumentId.of("quickshop", "preview")
    private val confirmationDocument = UiDocumentId.of("quickshop", "confirm-trade")
    private val controlDocument = UiDocumentId.of("quickshop", "control")
    private val createDocument = UiDocumentId.of("quickshop", "create")
    private val confirmAction = UiElementId.of("confirm")
    private val dismissAction = UiElementId.of("dismiss")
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
        for (document in listOf(tradeDocument, confirmationDocument, createDocument, controlDocument, productDocument, resultDocument, previewDocument)) {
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
        available: Int,
        submit: Consumer<String>,
        cancel: Runnable
    ) {
        val item = shop.item
        val buy = shop.isSelling
        val actionLabel = if (buy) "inventory-ui.buy" else "inventory-ui.sell"
        val priceLine = text(plugin, player, "menu.price-per-stack", Util.getItemStackName(item),
            price.orEmpty(), item.amount.toString())
        val document = productDetails(plugin, player, shop, tradeDocument, priceLine, available)
        if (maximum > 0) {
            document.addInput(UiTextInput(amountField, text(plugin, player, "inventory-ui.amount", maximum.toString()),
                "1", 10, true, null))
        }
        document.addAction(UiActionElement.builder(confirmAction, text(plugin, player, actionLabel))
            .item(itemIcon(item))
            .enabled(maximum > 0).build())
        if (maximum > 0) {
            document.addAction(UiActionElement.builder(allAction, text(plugin, player, "inventory-ui.all")).build())
        }
        open(plugin, player, document.build(), cancel) { interaction ->
            val amount = when (interaction.elementId()) {
                allAction -> maximum
                confirmAction -> interaction.input(amountField).orElse("").trim().toIntOrNull()
                else -> return@open null
            }
            if (amount == null || amount !in 1..maximum) {
                reportInvalid(plugin, player, "inventory-ui.invalid-amount")
                return@open null
            }
            Runnable {
                val confirmation = UiDocument.builder(confirmationDocument, text(plugin, player, "inventory-ui.confirm"))
                    .addBody(UiTextBlock.of(priceLine))
                    .addBody(UiTextBlock.of(text(plugin, player, "inventory-ui.selected-quantity", amount.toString())))
                    .addAction(UiActionElement.builder(confirmAction, text(plugin, player, actionLabel)).build())
                    .build()
                open(plugin, player, confirmation, cancel) { confirmed ->
                    if (confirmed.elementId() == confirmAction) Runnable { submit.accept(amount.toString()) } else null
                }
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
        cancel: Runnable
    ) {
        val document = UiDocument.builder(createDocument, text(plugin, player, "inventory-ui.create"))
            .addInput(UiTextInput(priceField, text(plugin, player, "inventory-ui.price"),
                presetPrice.orEmpty(), 32, true, null))
        val item = itemIcon(shopItem)
        val sellingLabel = if (selectType) "inventory-ui.create-selling" else "inventory-ui.create"
        document.addAction(UiActionElement.builder(sellingShop, text(plugin, player, sellingLabel)).item(item).build())
        if (selectType && canCreateBuyingShop) {
            document.addAction(UiActionElement.builder(buyingShop, text(plugin, player, "inventory-ui.create-buying"))
                .item(item).build())
        }
        open(plugin, player, document.build(), cancel) { interaction ->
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
        options: List<ControlPanelOption>
    ) {
        if (!canManage(player, shop)) return
        val document = UiDocument.builder(controlDocument, legacyText.deserialize(title))
        val byId = mutableMapOf<UiElementId, ControlPanelOption>()
        for ((index, option) in options.withIndex()) {
            val label = legacyText.deserialize(option.label)
            val command = option.command
            if (command == null) {
                document.addBody(UiTextBlock.of(label))
                continue
            }
            val id = UiElementId.of("option-$index")
            byId[id] = option
            document.addAction(UiActionElement.builder(id, label)
                .tooltip(legacyText.deserialize(option.tooltip.orEmpty())).build())
        }
        if (byId.values.any { it.requiresInput }) {
            document.addInput(UiTextInput(argumentField, text(plugin, player, "inventory-ui.argument"),
                "", 120, true, null))
        }
        val location = shop.location.clone()
        open(plugin, player, document.build(), Runnable {}) { interaction ->
            val option = byId[interaction.elementId()] ?: return@open null
            val argument = if (option.requiresInput) interaction.input(argumentField).orElse("").trim() else ""
            if (option.requiresInput && (argument.isEmpty() || argument.length > 120 || argument.any { it.isISOControl() })) {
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
                if (option.requiresInput && targetShop(plugin, player) !== shop) {
                    plugin.text().of(player, "not-looking-at-shop").send()
                    return@Runnable
                }
                val command = option.command.orEmpty().removePrefix("/qs ").trim()
                player.performCommand("quickshop:qs " + if (argument.isEmpty()) command else "$command $argument")
            }
        }
    }

    @JvmStatic
    fun openProduct(plugin: QuickShop, player: Player, shop: Shop, price: String?, available: Int) {
        val item = shop.item
        val priceLine = text(plugin, player, "menu.price-per-stack", Util.getItemStackName(item),
            price.orEmpty(), item.amount.toString())
        val document = productDetails(plugin, player, shop, productDocument, priceLine, available)
        openReadOnly(plugin, player, document, item)
    }

    /** 商品プレビュー。閲覧専用で、アイテムを取り出せる独自インベントリは使わない */
    @JvmStatic
    fun openPreview(plugin: QuickShop, player: Player, item: ItemStack) {
        val document = UiDocument.builder(previewDocument, text(plugin, player, "menu.preview"))
            .addBody(UiTextBlock.of(Component.text(Util.getItemStackName(item))))
            .addBody(UiTextBlock.of(text(plugin, player, "quickshop-gui-preview")))
        openReadOnly(plugin, player, document, item)
    }

    @JvmStatic
    fun openTradeResult(plugin: QuickShop, player: Player, item: ItemStack, title: String, lines: List<String>) {
        val document = UiDocument.builder(resultDocument, legacyText.deserialize(title))
        for (line in lines) document.addBody(UiTextBlock.of(legacyText.deserialize(line)))
        openReadOnly(plugin, player, document, item)
    }

    private fun productDetails(
        plugin: QuickShop,
        player: Player,
        shop: Shop,
        id: UiDocumentId,
        price: Component,
        available: Int
    ): UiDocument.Builder {
        val item = shop.item
        val availability = if (available == -1) plugin.text().of(player, "signs.unlimited").forLocale()
            else available.toString()
        val document = UiDocument.builder(id, text(plugin, player, "menu.shop-information"))
            .addBody(UiTextBlock.of(text(plugin, player, "menu.owner", shop.ownerName())))
            .addBody(UiTextBlock.of(text(plugin, player, if (shop.isSelling) "menu.stock" else "menu.space", availability)))
            .addBody(UiTextBlock.of(price))
            .addBody(UiTextBlock.of(text(plugin, player,
                if (shop.isSelling) "menu.this-shop-is-selling" else "menu.this-shop-is-buying")))
        if (Util.isTool(item.type)) {
            document.addBody(UiTextBlock.of(text(plugin, player, "menu.damage-percent-remaining", Util.getToolPercentage(item))))
        }
        val meta = item.itemMeta ?: return document
        if (!(meta.hasItemFlag(ItemFlag.HIDE_ENCHANTS) && plugin.config.getBoolean("respect-item-flag"))) {
            for ((enchantment, level) in meta.enchants) {
                document.addBody(UiTextBlock.of(Component.text("${MsgUtil.getEnchi18n(enchantment)} ${RomanNumber.toRoman(level)}")))
            }
            if (meta is EnchantmentStorageMeta) {
                for ((enchantment, level) in meta.storedEnchants) {
                    document.addBody(UiTextBlock.of(Component.text("${MsgUtil.getEnchi18n(enchantment)} ${RomanNumber.toRoman(level)}")))
                }
            }
        }
        if (meta is PotionMeta) {
            @Suppress("DEPRECATION")
            val baseEffect = meta.basePotionData?.type?.effectType
            if (baseEffect != null) {
                document.addBody(UiTextBlock.of(Component.text(MsgUtil.getPotioni18n(baseEffect))))
            }
            for (effect in meta.customEffects) {
                val level = effect.amplifier + 1
                document.addBody(UiTextBlock.of(Component.text("${MsgUtil.getPotioni18n(effect.type)} $level")))
            }
        }
        return document
    }

    private fun openReadOnly(plugin: QuickShop, player: Player, document: UiDocument.Builder, item: ItemStack) {
        document.addAction(UiActionElement.builder(dismissAction, text(plugin, player, "inventory-ui.close"))
            .item(itemIcon(item)).build())
        open(plugin, player, document.build(), Runnable {}) { interaction ->
            if (interaction.elementId() == dismissAction) Runnable {} else null
        }
    }

    private fun itemIcon(item: ItemStack): UiItemSpec {
        val icon = UiItemSpec.builder(item.type.key.toString()).name(item.displayName())
        val meta = item.itemMeta ?: return icon.build()
        meta.lore()?.let(icon::lore)
        if (meta.hasCustomModelData()) icon.customModelData(meta.customModelData)
        if (meta.hasEnchants() || (meta is EnchantmentStorageMeta && meta.hasStoredEnchants())) icon.glint(true)
        if (meta is Damageable && meta.hasDamage()) {
            icon.components(org.mituba01.negilib.api.model.UiItemComponents.builder().damage(meta.damage).build())
        }
        return icon.build()
    }

    // MsgUtil.sendControlPanelInfo と同じ条件（モデレーターか quickshop.other.control）
    private fun canManage(player: Player, shop: Shop): Boolean =
        Util.canManageShop(player, shop, "quickshop.other.control")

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
        operation: (UiInteraction) -> Runnable?
    ) {
        val service = service ?: run {
            cancel.run()
            return
        }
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
                    val active = service.activeSession(playerId).orElse(null)
                    if (active?.sessionId() != interaction.sessionId() || !active.active()) {
                        cancel.run()
                    } else {
                        service.close(interaction.sessionId(), CloseReason.USER)
                        action.run()
                    }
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
                    cancel.run()
                    reportInvalid(plugin, player, "inventory-ui.open-failed")
                }
            }
        } catch (exception: RuntimeException) {
            plugin.logger.log(Level.WARNING, "Could not open the NegiLib shop inventory", exception)
            if (resolved.compareAndSet(false, true)) {
                cancel.run()
                reportInvalid(plugin, player, "inventory-ui.open-failed")
            }
        }
    }

    private fun reportInvalid(plugin: QuickShop, player: Player, key: String) {
        player.scheduler.run(plugin, { plugin.text().of(player, key).send() }, null)
    }

    private fun text(plugin: QuickShop, player: Player, key: String, vararg arguments: String): Component =
        legacyText.deserialize(plugin.text().of(player, key, *arguments).forLocale())
}
