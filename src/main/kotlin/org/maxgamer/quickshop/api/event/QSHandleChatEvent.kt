package org.maxgamer.quickshop.api.event

import org.bukkit.entity.Player

/**
 * @param sender  The chat sender
 * @param message The chat content that pass to the QuickShop
 */
open class QSHandleChatEvent(open val sender: Player, open var message: String) : AbstractQSEvent() {
    override fun toString(): String = "QSHandleChatEvent(sender=$sender, message=$message)"
}
