/*
 * This file is a part of project QuickShop, the name is SimpleCommandManager.kt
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

package org.maxgamer.quickshop.command

import com.google.common.collect.Sets
import org.bukkit.Sound
import org.bukkit.command.Command
import org.bukkit.command.CommandExecutor
import org.bukkit.command.CommandSender
import org.bukkit.command.TabCompleter
import org.bukkit.entity.Player
import org.maxgamer.quickshop.QuickShop
import org.maxgamer.quickshop.api.command.CommandContainer
import org.maxgamer.quickshop.api.command.CommandHandler
import org.maxgamer.quickshop.api.command.CommandManager
import org.maxgamer.quickshop.command.subcommand.*
import org.maxgamer.quickshop.command.subcommand.silent.*
import org.maxgamer.quickshop.util.MsgUtil
import org.maxgamer.quickshop.util.Util
import java.util.function.Supplier

class SimpleCommandManager(val plugin: QuickShop) : CommandManager, TabCompleter, CommandExecutor {
    // 外部からの登録を許すため、スレッドセーフな集合にする
    val cmds: MutableSet<CommandContainer> = Sets.newCopyOnWriteArraySet()

    val rootContainer: CommandContainer = CommandContainer.builder()
        .prefix("")
        .permission(null)
        .executor(SubCommand_ROOT(plugin))
        .build()

    // 組み込みコマンドはアドオンから黙って差し替えられないように保護する
    private val builtInCmds: MutableSet<CommandContainer> = Sets.newCopyOnWriteArraySet()

    init {
        fun register(prefix: String, executor: CommandHandler<*>, vararg permissions: String?, hidden: Boolean = false) {
            val builder = CommandContainer.builder().prefix(prefix).hidden(hidden).executor(executor)
            permissions.forEach { builder.permission(it) }
            registerCmd(builder.build())
        }

        register("help", SubCommand_Help(plugin), null)
        register("unlimited", SubCommand_Unlimited(plugin), "quickshop.unlimited")
        register("silentunlimited", SubCommand_SilentUnlimited(plugin), "quickshop.unlimited", hidden = true)
        register("alwayscounting", SubCommand_AlwaysCounting(plugin), "quickshop.alwayscounting")
        register("silentalwayscounting", SubCommand_SilentAlwaysCounting(plugin), "quickshop.alwayscounting", hidden = true)
        register("transfer", SubCommand_Transfer(plugin), "quickshop.transfer")
        register("setowner", SubCommand_SetOwner(plugin), "quickshop.setowner")
        register("owner", SubCommand_SetOwner(plugin), "quickshop.setowner", hidden = true)
        register("amount", SubCommand_Amount(plugin), null)
        register("buy", SubCommand_Buy(plugin), "quickshop.create.buy")
        register("sell", SubCommand_Sell(plugin), "quickshop.create.sell")
        register("silentbuy", SubCommand_SilentBuy(plugin), "quickshop.create.buy", hidden = true)
        register("silentsell", SubCommand_SilentSell(plugin), "quickshop.create.sell", hidden = true)
        register("price", SubCommand_Price(plugin), "quickshop.create.changeprice")
        register("remove", SubCommand_Remove(plugin), null)
        register("silentremove", SubCommand_SilentRemove(plugin), null, hidden = true)
        register("empty", SubCommand_Empty(plugin), "quickshop.empty")
        register("refill", SubCommand_Refill(plugin), "quickshop.refill")
        register("silentempty", SubCommand_SilentEmpty(plugin), "quickshop.empty", hidden = true)
        register("silentpreview", SubCommand_SilentPreview(plugin), "quickshop.preview", hidden = true)
        register("clean", SubCommand_Clean(plugin), "quickshop.clean")
        register("reload", SubCommand_Reload(plugin), "quickshop.reload")
        register("about", SubCommand_About(plugin), "quickshop.about")
        register("debug", SubCommand_Debug(plugin), "quickshop.debug")
        register("fetchmessage", SubCommand_FetchMessage(), "quickshop.fetchmessage")
        register("info", SubCommand_Info(plugin), "quickshop.info")
        register("paste", SubCommand_Paste(plugin), "quickshop.paste")
        register("staff", SubCommand_Staff(plugin), "quickshop.staff")
        register("create", SubCommand_Create(plugin), "quickshop.create.cmd", "quickshop.create.sell")
        register("update", SubCommand_Update(), "quickshop.alerts", hidden = true)
        register("find", SubCommand_Find(plugin), "quickshop.find")
        register("supercreate", SubCommand_SuperCreate(plugin), "quickshop.create.admin", "quickshop.create.sell")
        register("cleanghost", SubCommand_CleanGhost(plugin), "quickshop.cleanghost", hidden = true)
        register("reset", SubCommand_Reset(plugin), "quickshop.reset", hidden = true)
        register("convertlog", SubCommand_LogConvert(plugin), "quickshop.convertlog", hidden = true)
        register("recovery", SubCommand_Recovery(plugin), "quickshop.recovery", hidden = true)
        register("tradestatus", SubCommand_TradeStatus(plugin), "quickshop.recovery", hidden = true)
        register("export", SubCommand_Export(), "quickshop.export", hidden = true)
        register("convert", SubCommand_Convert(plugin), "quickshop.convert", hidden = true)
        registerCmd(
            CommandContainer.builder()
                .prefix("size")
                .permission("quickshop.create.stacks")
                .permission("quickshop.create.changeamount")
                .executor(SubCommand_Size(plugin))
                .disabledSupplier(Supplier { !plugin.isAllowStack })
                .disablePlaceholder(plugin.text().of("command.feature-not-enabled").forLocale())
                .build()
        )
        register("item", SubCommand_Item(plugin), "quickshop.create.changeitem")
        registerCmd(
            CommandContainer.builder()
                .prefix("removeall")
                .selectivePermission("quickshop.removeall.other")
                .selectivePermission("quickshop.removeall.self")
                .executor(SubCommand_RemoveAll(plugin))
                .build()
        )
        register("removeworld", SubCommand_RemoveWorld(plugin), "quickshop.removeworld")
        register("currency", SubCommand_Currency(plugin), "quickshop.currency")
        register("taxaccount", SubCommand_TaxAccount(plugin), "quickshop.taxaccount")
        register("toggledisplay", SubCommand_ToggleDisplay(plugin), "quickshop.toggledisplay")
        registerCmd(
            CommandContainer.builder()
                .prefix("purge")
                .permission("quickshop.purge")
                .disabledSupplier(Supplier { !plugin.config.getBoolean("purge.enabled") })
                .executor(SubCommand_Purge(plugin))
                .build()
        )
        builtInCmds.addAll(cmds)
    }

    /**
     * This is a interface to allow addons to register the subcommand into quickshop command manager.
     *
     * @param container The command container to register
     * @throws IllegalStateException Will throw the error if the prefix conflicts with a registered built-in command.
     */
    @Synchronized
    override fun registerCmd(container: CommandContainer) {
        if (container in cmds) {
            Util.debugLog("Dupe subcommand registering: $container")
            return
        }
        if (cmds.any { it.prefix.equals(container.prefix, ignoreCase = true) && it in builtInCmds }) {
            throw IllegalStateException(
                "The subcommand prefix ${container.prefix} is already registered by QuickShop. Unregister it first to replace it."
            )
        }
        container.bakeExecutorType()
        cmds.removeIf { it.prefix.equals(container.prefix, ignoreCase = true) }
        cmds.add(container)
    }

    /**
     * This is a interface to allow addons to unregister the registered/butil-in subcommand from command manager.
     *
     * @param container The command container to unregister
     */
    @Synchronized
    override fun unregisterCmd(container: CommandContainer) {
        cmds.remove(container)
        builtInCmds.remove(container)
    }

    /**
     * Gets a list contains all registered commands
     *
     * @return All registered commands.
     */
    override val registeredCommands: List<CommandContainer>
        get() = ArrayList(cmds)

    override fun onCommand(
        sender: CommandSender,
        command: Command,
        commandLabel: String,
        cmdArg: Array<String>,
    ): Boolean {
        val bootError = plugin.bootError
        if (bootError != null && (cmdArg.isEmpty() || !"paste".equals(cmdArg[0], ignoreCase = true))) {
            bootError.printErrors(sender)
            return true
        }
        if (sender is Player && plugin.config.getBoolean("effect.sound.oncommand")) {
            sender.playSound(sender.location, Sound.ENTITY_EXPERIENCE_ORB_PICKUP, 80.0f, 1.0f)
        }

        if (cmdArg.isEmpty()) {
            //Handle main command
            Util.debugLog("Print help cause no args (/qs)")
            rootContainer.handler().onCommand(sender, commandLabel, EMPTY_ARGS)
            return true
        }
        //Handle subcommand
        val passThroughArgs = cmdArg.copyOfRange(1, cmdArg.size)
        val container = cmds.firstOrNull { it.prefix.equals(cmdArg[0], ignoreCase = true) }
        if (container == null) {
            Util.debugLog("All checks failed, print helps")
            rootContainer.handler().onCommand(sender, commandLabel, passThroughArgs)
            return true
        }
        if (container.isCurrentlyDisabled) {
            MsgUtil.sendDirectMessage(sender, container.getDisableText(sender))
            return true
        }
        if (!isAdapt(container, sender)) {
            plugin.sendText(sender, "command-type-mismatch", container.getExecutorType().simpleName)
            return true
        }
        if (!hasRequiredPermissions(sender, commandLabel, passThroughArgs, container, Action.EXECUTE)) {
            plugin.sendText(sender, "no-permission")
            return true
        }
        Util.debugLog("Execute container: ${container.prefix} - ${cmdArg[0]}")
        container.handler().onCommand(sender, commandLabel, passThroughArgs)
        return true
    }

    override fun onTabComplete(
        sender: CommandSender,
        command: Command,
        commandLabel: String,
        cmdArg: Array<String>,
    ): MutableList<String>? {
        // No args, it shouldn't happened
        if (plugin.bootError != null) {
            return mutableListOf()
        }
        if (sender is Player && plugin.config.getBoolean("effect.sound.ontabcomplete")) {
            sender.playSound(sender.location, Sound.BLOCK_DISPENSER_FAIL, 80.0f, 1.0f)
        }
        if (cmdArg.size <= 1) {
            //If no args or one args passed, return the sub command list matching
            val firstArg = cmdArg.firstOrNull() ?: ""
            return cmds.filter {
                it.prefix.startsWith(firstArg, ignoreCase = true) &&
                        hasRequiredPermissions(sender, commandLabel, EMPTY_ARGS, it, Action.TAB_COMPLETE) &&
                        !it.isHidden && !it.isCurrentlyDisabled
            }.mapTo(ArrayList()) { it.prefix }
        }
        // If two args passed, tab-completing the subcommand args
        val passThroughArgs = cmdArg.copyOfRange(1, cmdArg.size)
        val container = cmds.firstOrNull { it.prefix.startsWith(cmdArg[0], ignoreCase = true) } ?: return mutableListOf()
        if (!isAdapt(container, sender) ||
            !hasRequiredPermissions(sender, commandLabel, passThroughArgs, container, Action.TAB_COMPLETE)
        ) {
            return mutableListOf()
        }
        Util.debugLog("Tab-complete container: ${container.prefix}")
        return container.handler().onTabComplete(sender, commandLabel, passThroughArgs)?.toMutableList()
    }

    private fun hasRequiredPermissions(
        sender: CommandSender,
        commandLabel: String,
        cmdArg: Array<String>,
        container: CommandContainer,
        action: Action,
    ): Boolean = checkPermissions(sender, commandLabel, cmdArg, container.permissions, PermissionType.REQUIRE, action) &&
            checkPermissions(sender, commandLabel, cmdArg, container.selectivePermissions, PermissionType.SELECTIVE, action)

    private fun checkPermissions(
        sender: CommandSender,
        commandLabel: String,
        cmdArg: Array<String>,
        permissionList: List<String?>?,
        permissionType: PermissionType,
        action: Action,
    ): Boolean {
        if (permissionList.isNullOrEmpty()) {
            return true
        }
        val permissionManager = QuickShop.getPermissionManager()
        if (permissionType == PermissionType.REQUIRE) {
            for (requirePermission in permissionList) {
                if (!requirePermission.isNullOrEmpty() && !permissionManager.hasPermission(sender, requirePermission)) {
                    Util.debugLog(
                        "Sender ${sender.name} trying ${action.actionName} the command: $commandLabel " +
                                "${Util.array2String(cmdArg)}, but no permission $requirePermission"
                    )
                    return false
                }
            }
            return true
        }
        if (permissionList.any { !it.isNullOrEmpty() && permissionManager.hasPermission(sender, it) }) {
            return true
        }
        Util.debugLog(
            "Sender ${sender.name} trying $action the command: $commandLabel ${Util.array2String(cmdArg)}, " +
                    "but does no have one of those permissions: $permissionList"
        )
        return false
    }

    private fun isAdapt(container: CommandContainer, sender: CommandSender): Boolean =
        container.getExecutorType().isInstance(sender)

    // 送信者の型は isAdapt で確認済みなので、ここでは送信者型を消去して呼び出す
    @Suppress("UNCHECKED_CAST")
    private fun CommandContainer.handler(): CommandHandler<CommandSender> = executor as CommandHandler<CommandSender>

    private enum class Action(val actionName: String) {
        EXECUTE("execute"),
        TAB_COMPLETE("tab-complete"),
    }

    private enum class PermissionType {
        REQUIRE,
        SELECTIVE,
    }

    private companion object {
        val EMPTY_ARGS = emptyArray<String>()
    }
}
