/*
 * This file is a part of project QuickShop, the name is BungeeQuickChat.kt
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

package org.maxgamer.quickshop.chat.platform.minedown

import net.kyori.adventure.text.Component
import net.kyori.adventure.text.TextReplacementConfig
import net.kyori.adventure.text.serializer.gson.GsonComponentSerializer
import net.kyori.adventure.text.serializer.legacy.LegacyComponentSerializer
import net.md_5.bungee.api.chat.BaseComponent
import net.md_5.bungee.api.chat.ClickEvent
import net.md_5.bungee.api.chat.ComponentBuilder
import net.md_5.bungee.api.chat.HoverEvent
import net.md_5.bungee.api.chat.TextComponent
import net.md_5.bungee.chat.ComponentSerializer
import org.bukkit.ChatColor
import org.bukkit.command.CommandSender
import org.bukkit.entity.Player
import org.bukkit.inventory.ItemStack
import org.maxgamer.quickshop.QuickShop
import org.maxgamer.quickshop.api.chat.QuickChat
import org.maxgamer.quickshop.api.chat.QuickComponent
import org.maxgamer.quickshop.api.shop.Shop
import org.maxgamer.quickshop.chat.QuickComponentImpl
import org.maxgamer.quickshop.util.TextSplitter
import org.maxgamer.quickshop.util.Util
import java.nio.charset.StandardCharsets
import java.util.UUID
import java.util.logging.Level

/**
 * BungeeChat module to send complex chats and impl QuickChat
 *
 * @author Ghost_chu
 */
class BungeeQuickChat(private val plugin: QuickShop) : QuickChat {
    private val indexStrCache = arrayOf("{0}", "{1}", "{2}", "{3}", "{4}", "{5}", "{6}", "{7}", "{8}", "{9}")

    override fun send(receiver: CommandSender, component: QuickComponent?) {
        if (component == null) return
        when (val value = component.get()) {
            is Component -> receiver.sendMessage(value)
            is Array<*> -> if (value.isArrayOf<BaseComponent>()) {
                @Suppress("UNCHECKED_CAST")
                receiver.spigot().sendMessage(*(value as Array<BaseComponent>))
            } else {
                illegalComponent(value)
            }
            is BaseComponent -> receiver.spigot().sendMessage(value)
            else -> illegalComponent(value)
        }
    }

    private fun illegalComponent(value: Any) {
        Util.debugLog("Illegal component ${value.javaClass.name} sending to ${javaClass.name} processor, trying force sending.")
    }

    override fun send(receiver: CommandSender, message: String?) {
        if (message.isNullOrEmpty()) return
        receiver.spigot().sendMessage(*fromLegacyText(message))
    }

    override fun sendItemHologramChat(player: Player, text: String, itemStack: ItemStack) {
        player.sendMessage(renderItemChat(player, text, itemStack, Component.empty()))
    }

    override fun getItemHologramChat(shop: Shop, itemStack: ItemStack, player: Player, message: String): QuickComponent {
        var preview: Component = Component.empty()
        if (QuickShop.getPermissionManager().hasPermission(player, "quickshop.preview")) {
            preview = Component.space().append(
                LEGACY.deserialize(plugin.text().of(player, "menu.preview").forLocale())
                    .clickEvent(net.kyori.adventure.text.event.ClickEvent.runCommand("/qs silentpreview " + shop.runtimeRandomUniqueId))
            )
        }
        return QuickComponentImpl(renderItemChat(player, message, itemStack, preview))
    }

    override fun getItemTextComponent(player: Player, itemStack: ItemStack, text: String): QuickComponent {
        val preview = plugin.text().of(player, "menu.preview").forLocale()
        return QuickComponentImpl(renderItemChat(player, "$text $preview", itemStack, Component.empty()))
    }

    private fun renderItemChat(player: Player, message: String, item: ItemStack, suffix: Component): Component = try {
        val formatted = itemMessage(message, item).append(suffix)
        if (fitsInChat(formatted)) {
            formatted
        } else {
            val withoutHover = itemMessage(message, null).append(suffix)
            if (fitsInChat(withoutHover)) {
                withoutHover
            } else {
                LEGACY.deserialize(plugin.text().of(player, "menu.item-holochat-data-too-large").forLocale())
            }
        }
    } catch (exception: RuntimeException) {
        plugin.logger.log(Level.WARNING, "Failed to process item chat component", exception)
        LEGACY.deserialize(plugin.text().of(player, "menu.item-holochat-error").forLocale())
    }

    private fun itemMessage(message: String, hoverItem: ItemStack?): Component {
        val spilled = TextSplitter.deBakeItem(message)
        if (spilled == null) {
            val content = LEGACY.deserialize(message)
            return if (hoverItem == null || hoverItem.type.isAir) content else content.hoverEvent(hoverItem.asHoverEvent())
        }
        var name = GSON.deserialize(ComponentSerializer.toString(*spilled.components.orEmpty()))
        if (hoverItem != null && !hoverItem.type.isAir) {
            name = name.hoverEvent(hoverItem.asHoverEvent())
        }
        val placeholder = UUID.randomUUID().toString()
        val replacement = name
        return LEGACY.deserialize(spilled.left + placeholder + spilled.right)
            .replaceText(TextReplacementConfig.builder().matchLiteral(placeholder).replacement(replacement).once().build())
    }

    private fun fitsInChat(message: Component): Boolean =
        GSON.serialize(message).toByteArray(StandardCharsets.UTF_8).size <= MAX_CHAT_BYTES

    fun getIndexStr(index: Int): String = if (index <= 9) indexStrCache[index] else "{$index}"

    override fun sendExecutableChat(receiver: CommandSender, message: String, vararg textToCommandMapping: Map.Entry<String, String>) {
        val components = fromLegacyText(message).toMutableList()
        var index = 0
        replace@ for (replacement in textToCommandMapping) {
            for (i in components.indices) {
                val component = components[i] as? TextComponent ?: continue
                val indexStr = getIndexStr(index)
                val text = component.text
                if (!text.contains(indexStr)) continue
                val strings = text.split(indexStr, limit = 2)
                val component1 = TextComponent(strings[0])
                val component2 = TextComponent(strings[1])
                component1.copyFormatting(component)
                component2.copyFormatting(component)
                val clickEvent = ClickEvent(ClickEvent.Action.RUN_COMMAND, replacement.value)
                @Suppress("DEPRECATION")
                val hoverEvent = HoverEvent(HoverEvent.Action.SHOW_TEXT, fromLegacyText(replacement.key))
                for (baseComponent in fromLegacyText(replacement.key)) {
                    baseComponent.clickEvent = clickEvent
                    baseComponent.hoverEvent = hoverEvent
                    component1.addExtra(baseComponent)
                }
                components.removeAt(i)
                components.add(i, component2)
                components.add(i, component1)
                index++
                continue@replace
            }
        }
        receiver.spigot().sendMessage(*components.toTypedArray())
    }

    override fun sendExecutableChat(receiver: CommandSender, message: String, hoverText: String, command: String) {
        sendClickableChat(receiver, message, hoverText, ClickEvent(ClickEvent.Action.RUN_COMMAND, command))
    }

    override fun sendSuggestedChat(receiver: CommandSender, message: String, hoverText: String, command: String) {
        sendClickableChat(receiver, message, hoverText, ClickEvent(ClickEvent.Action.SUGGEST_COMMAND, command))
    }

    private fun sendClickableChat(receiver: CommandSender, message: String, hoverText: String, clickEvent: ClickEvent) {
        val components = fromLegacyText(
            ChatColor.DARK_PURPLE.toString() + plugin.text().of(receiver, "tableformat.left_begin").forLocale() + message
        )
        @Suppress("DEPRECATION")
        val hoverEvent = HoverEvent(HoverEvent.Action.SHOW_TEXT, fromLegacyText(hoverText))
        for (component in components) {
            component.clickEvent = clickEvent
            component.hoverEvent = hoverEvent
        }
        receiver.spigot().sendMessage(*components)
    }

    class BungeeComponentBuilder {
        private val builder = ComponentBuilder("").apply { removeComponent(0) }

        fun append(component: BaseComponent): BungeeComponentBuilder = apply {
            append(component, if (builder.cursor == -1) ComponentBuilder.FormatRetention.EVENTS else ComponentBuilder.FormatRetention.ALL)
        }

        fun append(components: Array<BaseComponent>): BungeeComponentBuilder = apply {
            for (component in components) append(component)
        }

        fun append(text: String): BungeeComponentBuilder = apply {
            append(text, if (builder.cursor == -1) ComponentBuilder.FormatRetention.EVENTS else ComponentBuilder.FormatRetention.ALL)
        }

        fun appendLegacy(vararg text: String): BungeeComponentBuilder = apply {
            if (text.isEmpty()) return this
            append(fromLegacyText(text.joinToString("")), ComponentBuilder.FormatRetention.EVENTS)
        }

        fun appendLegacyAndItem(left: String?, itemsComponent: Array<BaseComponent>?, right: String?): BungeeComponentBuilder = apply {
            val uuidStr = UUID.randomUUID().toString()
            var centerFound = false
            for (component in fromLegacyText(left + uuidStr + right)) {
                // 中央（アイテム名を差し込む位置）を探す
                if (!centerFound && component.toPlainText().contains(uuidStr)) {
                    centerFound = true
                    val text = (component as TextComponent).text.split(uuidStr, limit = 2)
                    val leftComponent = TextComponent(text[0])
                    leftComponent.copyFormatting(component)
                    val rightComponent = TextComponent(text[1])
                    rightComponent.copyFormatting(component)
                    itemsComponent?.forEach(leftComponent::addExtra)
                    append(leftComponent, ComponentBuilder.FormatRetention.EVENTS)
                    append(rightComponent, ComponentBuilder.FormatRetention.EVENTS)
                } else {
                    append(component, ComponentBuilder.FormatRetention.EVENTS)
                }
            }
        }

        fun appendLegacy(text: String): BungeeComponentBuilder = apply {
            append(fromLegacyText(text), ComponentBuilder.FormatRetention.EVENTS)
        }

        fun event(clickEvent: ClickEvent): BungeeComponentBuilder = apply { builder.event(clickEvent) }

        fun event(hoverEvent: HoverEvent): BungeeComponentBuilder = apply { builder.event(hoverEvent) }

        fun reset(): BungeeComponentBuilder = apply { builder.reset() }

        fun create(): Array<BaseComponent> = builder.create()

        fun color(color: net.md_5.bungee.api.ChatColor): ComponentBuilder = builder.color(color)

        // reset を常に考慮してしまう ComponentBuilder#append を補正する
        private fun append(component: BaseComponent, retention: ComponentBuilder.FormatRetention): ComponentBuilder {
            if (!isUsingResetCommitVersion) {
                builder.append(component, retention)
                return builder
            }
            var actualRetention = retention
            val parts = builder.parts
            var previous: BaseComponent? = parts.lastOrNull()
            if (component.isReset && actualRetention == ComponentBuilder.FormatRetention.ALL) {
                actualRetention = ComponentBuilder.FormatRetention.EVENTS
            }
            // ダミーのコンポーネントを置き換えるための処理
            if (previous == null && builder.cursor == -1) {
                previous = TextComponent("")
                builder.append(previous)
            }
            if (previous != null && (!component.isReset || actualRetention == ComponentBuilder.FormatRetention.EVENTS)) {
                component.copyFormatting(previous, actualRetention, false)
                parts.add(component)
                builder.resetCursor()
            } else {
                // 元の処理に従う
                builder.append(component, actualRetention)
            }
            return builder
        }

        private fun append(text: String, retention: ComponentBuilder.FormatRetention): ComponentBuilder =
            append(TextComponent(text), retention)

        private fun append(components: Array<BaseComponent>, retention: ComponentBuilder.FormatRetention): ComponentBuilder {
            for (component in components) append(component, retention)
            return builder
        }

        private companion object {
            private val isUsingResetCommitVersion = Util.isMethodAvailable(BaseComponent::class.java, "isReset")
        }
    }

    companion object {
        private const val MAX_CHAT_BYTES = 32767
        private val LEGACY: LegacyComponentSerializer = LegacyComponentSerializer.legacySection()
        private val GSON: GsonComponentSerializer = GsonComponentSerializer.gson()

        @JvmStatic
        @Suppress("DEPRECATION")
        fun fromLegacyText(text: String): Array<BaseComponent> =
            TextComponent.fromLegacyText(text, net.md_5.bungee.api.ChatColor.RESET)

        @JvmStatic
        fun toLegacyText(components: Array<BaseComponent>): String {
            val builder = StringBuilder()
            var lastComponent: BaseComponent? = null
            for (component in components) {
                var legacyText = component.toLegacyText()
                if (component.colorRaw == null && legacyText.startsWith("§f")) {
                    // toLegacyText が付ける余分な §f を取り除く
                    legacyText = legacyText.substring(2)
                }
                if (lastComponent != null && (
                        lastComponent.isBold != component.isBold ||
                            lastComponent.isItalic != component.isItalic ||
                            lastComponent.isObfuscated != component.isObfuscated ||
                            lastComponent.isStrikethrough != component.isStrikethrough ||
                            lastComponent.isUnderlined != component.isUnderlined
                        )
                ) {
                    builder.append("§r")
                }
                builder.append(legacyText)
                lastComponent = component
            }
            return builder.toString()
        }
    }
}
