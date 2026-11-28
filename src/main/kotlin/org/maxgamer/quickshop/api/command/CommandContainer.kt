/*
 * This file is a part of project QuickShop, the name is CommandContainer.kt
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

package org.maxgamer.quickshop.api.command

import org.bukkit.command.CommandSender
import org.maxgamer.quickshop.QuickShop
import java.util.Collections
import java.util.Objects
import java.util.function.Function
import java.util.function.Supplier

/**
 * サブコマンドの登録情報。アドオン互換のため、旧 Lombok 版と同じ getter/setter・Builder・equals/hashCode を提供する。
 * 旧版と同じく getDisableText 以外は継承先で上書きできる。
 */
open class CommandContainer private constructor(
    open var executor: CommandHandler<*>,
    /** Hide from help, tabcomplete */
    open var isHidden: Boolean,
    /** E.g you can use the command when having quickshop.removeall.self or quickshop.removeall.others permission */
    open var selectivePermissions: List<String?>?,
    /** E.g quickshop.unlimited */
    open var permissions: List<String?>?,
    /** E.g /qs <prefix> */
    open var prefix: String,
    /** Will show in the /qs help */
    open var description: String?,
    /** Set command is disabled or not. */
    open var isDisabled: Boolean,
    /** Set command is disabled or not. */
    open var disabledSupplier: Supplier<Boolean>?,
    /** Set the text shown if command disabled */
    open var disablePlaceholder: String?,
    /** Set the callback that should return a text to shown */
    open var disableCallback: Function<CommandSender?, String>?,
    private var bakedExecutorType: Class<*>?,
) {
    open fun getExecutorType(): Class<*> {
        if (bakedExecutorType == null) {
            bakeExecutorType()
        }
        return bakedExecutorType ?: Any::class.java
    }

    open fun setExecutorType(executorType: Class<*>?) {
        bakedExecutorType = executorType
    }

    open fun bakeExecutorType() {
        // 合成メソッドやブリッジを除いた onCommand の第1引数型を送信者の型とする（無ければ onTabComplete）
        val methods = executor.javaClass.methods.filter {
            it.parameterCount == 3 && !it.isSynthetic && !it.isBridge
        }
        val handler = methods.firstOrNull { it.name == "onCommand" } ?: methods.firstOrNull { it.name == "onTabComplete" }
        bakedExecutorType = handler?.parameterTypes?.get(0) ?: Any::class.java
    }

    fun getDisableText(sender: CommandSender): String {
        val callback = disableCallback
        val placeholder = disablePlaceholder
        return when {
            callback != null -> callback.apply(sender)
            !placeholder.isNullOrEmpty() -> placeholder
            else -> QuickShop.getInstance().text().of(sender, "command.feature-not-enabled").forLocale()
        }
    }

    override fun equals(other: Any?): Boolean {
        if (other === this) return true
        if (other !is CommandContainer || !other.canEqual(this)) return false
        return executor == other.executor &&
                isHidden == other.isHidden &&
                selectivePermissions == other.selectivePermissions &&
                permissions == other.permissions &&
                prefix == other.prefix &&
                description == other.description &&
                isDisabled == other.isDisabled &&
                disabledSupplier == other.disabledSupplier &&
                disablePlaceholder == other.disablePlaceholder &&
                disableCallback == other.disableCallback &&
                getExecutorType() == other.getExecutorType()
    }

    protected open fun canEqual(other: Any?): Boolean = other is CommandContainer

    override fun hashCode(): Int = Objects.hash(
        executor, isHidden, selectivePermissions, permissions, prefix, description,
        isDisabled, disabledSupplier, disablePlaceholder, disableCallback, getExecutorType(),
    )

    override fun toString(): String =
        "CommandContainer(executor=$executor, hidden=$isHidden, selectivePermissions=$selectivePermissions, " +
                "permissions=$permissions, prefix=$prefix, description=$description, disabled=$isDisabled, " +
                "disabledSupplier=$disabledSupplier, disablePlaceholder=$disablePlaceholder, " +
                "disableCallback=$disableCallback, executorType=${getExecutorType()})"

    /**
     * 外部アドオン互換のための Builder（旧 Lombok `@Builder` + `@Singular` と同じメソッド構成）。
     */
    open class CommandContainerBuilder internal constructor() {
        private var executor: CommandHandler<*>? = null
        private var hidden = false
        private var selectivePermissions: ArrayList<String?>? = null
        private var permissions: ArrayList<String?>? = null
        private var prefix: String? = null
        private var description: String? = null
        private var disabled = false
        private var disabledSupplier: Supplier<Boolean>? = null
        private var disablePlaceholder: String? = null
        private var disableCallback: Function<CommandSender?, String>? = null
        private var executorType: Class<*>? = null

        fun executor(executor: CommandHandler<*>): CommandContainerBuilder = apply { this.executor = executor }

        fun hidden(hidden: Boolean): CommandContainerBuilder = apply { this.hidden = hidden }

        fun selectivePermission(selectivePermission: String?): CommandContainerBuilder = apply {
            (selectivePermissions ?: ArrayList<String?>().also { selectivePermissions = it }).add(selectivePermission)
        }

        fun selectivePermissions(selectivePermissions: Collection<String?>): CommandContainerBuilder = apply {
            (this.selectivePermissions ?: ArrayList<String?>().also { this.selectivePermissions = it }).addAll(selectivePermissions)
        }

        fun clearSelectivePermissions(): CommandContainerBuilder = apply { selectivePermissions?.clear() }

        fun permission(permission: String?): CommandContainerBuilder = apply {
            (permissions ?: ArrayList<String?>().also { permissions = it }).add(permission)
        }

        fun permissions(permissions: Collection<String?>): CommandContainerBuilder = apply {
            (this.permissions ?: ArrayList<String?>().also { this.permissions = it }).addAll(permissions)
        }

        fun clearPermissions(): CommandContainerBuilder = apply { permissions?.clear() }

        fun prefix(prefix: String): CommandContainerBuilder = apply { this.prefix = prefix }

        fun description(description: String?): CommandContainerBuilder = apply { this.description = description }

        fun disabled(disabled: Boolean): CommandContainerBuilder = apply { this.disabled = disabled }

        fun disabledSupplier(disabledSupplier: Supplier<Boolean>?): CommandContainerBuilder =
            apply { this.disabledSupplier = disabledSupplier }

        fun disablePlaceholder(disablePlaceholder: String?): CommandContainerBuilder =
            apply { this.disablePlaceholder = disablePlaceholder }

        fun disableCallback(disableCallback: Function<CommandSender?, String>?): CommandContainerBuilder =
            apply { this.disableCallback = disableCallback }

        fun executorType(executorType: Class<*>?): CommandContainerBuilder = apply { this.executorType = executorType }

        fun build(): CommandContainer = CommandContainer(
            executor ?: throw NullPointerException("executor is marked non-null but is null"),
            hidden,
            snapshot(selectivePermissions),
            snapshot(permissions),
            prefix ?: throw NullPointerException("prefix is marked non-null but is null"),
            description,
            disabled,
            disabledSupplier,
            disablePlaceholder,
            disableCallback,
            executorType,
        )

        override fun toString(): String =
            "CommandContainer.CommandContainerBuilder(executor=$executor, hidden=$hidden, " +
                    "selectivePermissions=$selectivePermissions, permissions=$permissions, prefix=$prefix, " +
                    "description=$description, disabled=$disabled, disabledSupplier=$disabledSupplier, " +
                    "disablePlaceholder=$disablePlaceholder, disableCallback=$disableCallback, executorType=$executorType)"

        // Lombok の @Singular と同じく、変更不可のリストへ固定する
        private fun snapshot(values: List<String?>?): List<String?> = when (values?.size ?: 0) {
            0 -> Collections.emptyList()
            1 -> Collections.singletonList(values!![0])
            else -> Collections.unmodifiableList(ArrayList(values!!))
        }
    }

    companion object {
        @JvmStatic
        fun builder(): CommandContainerBuilder = CommandContainerBuilder()
    }
}
