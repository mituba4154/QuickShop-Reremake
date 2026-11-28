package org.maxgamer.quickshop.api.chat

import net.md_5.bungee.api.chat.BaseComponent

@Suppress("UNCHECKED_CAST")
class ComponentPackage(vararg components: BaseComponent) {
    // Java 版と同じく渡された配列をそのまま保持する
    val components: Array<BaseComponent> = components as Array<BaseComponent>
}
