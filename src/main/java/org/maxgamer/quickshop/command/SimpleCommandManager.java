/*
 * This file is a part of project QuickShop, the name is SimpleCommandManager.java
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

package org.maxgamer.quickshop.command;

import com.google.common.collect.Sets;
import lombok.Data;
import org.bukkit.Sound;
import org.bukkit.command.Command;
import org.bukkit.command.CommandExecutor;
import org.bukkit.command.CommandSender;
import org.bukkit.command.TabCompleter;
import org.bukkit.entity.Player;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.maxgamer.quickshop.QuickShop;
import org.maxgamer.quickshop.api.command.CommandContainer;
import org.maxgamer.quickshop.api.command.CommandManager;
import org.maxgamer.quickshop.command.subcommand.*;
import org.maxgamer.quickshop.command.subcommand.silent.*;
import org.maxgamer.quickshop.util.MsgUtil;
import org.maxgamer.quickshop.util.Util;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Set;

@Data
@SuppressWarnings("unchecked")
public class SimpleCommandManager implements CommandManager, TabCompleter, CommandExecutor {
    private static final String[] EMPTY_ARGS = new String[0];
    private final Set<CommandContainer> cmds = Sets.newCopyOnWriteArraySet(); //Because we open to allow register, so this should be thread-safe
    private final QuickShop plugin;
    private final CommandContainer rootContainer;
    // 組み込みコマンドはアドオンから黙って差し替えられないように保護する
    @lombok.Getter(lombok.AccessLevel.NONE)
    private final Set<CommandContainer> builtInCmds = Sets.newCopyOnWriteArraySet();

    public SimpleCommandManager(QuickShop plugin) {
        this.plugin = plugin;
        this.rootContainer = CommandContainer.builder()
                .prefix("")
                .permission(null)
                .executor(new SubCommand_ROOT(plugin))
                .build();
        registerCmd(
                CommandContainer.builder()
                        .prefix("help")
                        .permission(null)
                        .executor(new SubCommand_Help(plugin))
                        .build());
        registerCmd(
                CommandContainer.builder()
                        .prefix("unlimited")
                        .permission("quickshop.unlimited")
                        .executor(new SubCommand_Unlimited(plugin))
                        .build());
        registerCmd(
                CommandContainer.builder()
                        .prefix("silentunlimited")
                        .hidden(true)
                        .permission("quickshop.unlimited")
                        .executor(new SubCommand_SilentUnlimited(plugin))
                        .build());
        registerCmd(
                CommandContainer.builder()
                        .prefix("alwayscounting")
                        .hidden(false)
                        .permission("quickshop.alwayscounting")
                        .executor(new SubCommand_AlwaysCounting(plugin))
                        .build());
        registerCmd(
                CommandContainer.builder()
                        .prefix("silentalwayscounting")
                        .hidden(true)
                        .permission("quickshop.alwayscounting")
                        .executor(new SubCommand_SilentAlwaysCounting(plugin))
                        .build());
        registerCmd(
                CommandContainer.builder()
                        .prefix("transfer")
                        .permission("quickshop.transfer")
                        .executor(new SubCommand_Transfer(plugin))
                        .build());
        registerCmd(
                CommandContainer.builder()
                        .prefix("setowner")
                        .permission("quickshop.setowner")
                        .executor(new SubCommand_SetOwner(plugin))
                        .build());
        registerCmd(
                CommandContainer.builder()
                        .prefix("owner")
                        .hidden(true)
                        .permission("quickshop.setowner")
                        .executor(new SubCommand_SetOwner(plugin))
                        .build());
        registerCmd(
                CommandContainer.builder()
                        .prefix("amount")
                        .permission(null)
                        .executor(new SubCommand_Amount(plugin))
                        .build());
        registerCmd(
                CommandContainer.builder()
                        .prefix("buy")
                        .permission("quickshop.create.buy")
                        .executor(new SubCommand_Buy(plugin))
                        .build());
        registerCmd(
                CommandContainer.builder()
                        .prefix("sell")
                        .permission("quickshop.create.sell")
                        .executor(new SubCommand_Sell(plugin))
                        .build());
        registerCmd(
                CommandContainer.builder()
                        .prefix("silentbuy")
                        .hidden(true)
                        .permission("quickshop.create.buy")
                        .executor(new SubCommand_SilentBuy(plugin))
                        .build());
        registerCmd(
                CommandContainer.builder()
                        .prefix("silentsell")
                        .hidden(true)
                        .permission("quickshop.create.sell")
                        .executor(new SubCommand_SilentSell(plugin))
                        .build());
        registerCmd(
                CommandContainer.builder()
                        .prefix("price")
                        .permission("quickshop.create.changeprice")
                        .executor(new SubCommand_Price(plugin))
                        .build());
        registerCmd(
                CommandContainer.builder()
                        .prefix("remove")
                        .permission(null)
                        .executor(new SubCommand_Remove(plugin))
                        .build());
        registerCmd(
                CommandContainer.builder()
                        .prefix("silentremove")
                        .hidden(true)
                        .permission(null)
                        .executor(new SubCommand_SilentRemove(plugin))
                        .build());
        registerCmd(
                CommandContainer.builder()
                        .prefix("empty")
                        .permission("quickshop.empty")
                        .executor(new SubCommand_Empty(plugin))
                        .build());
        registerCmd(
                CommandContainer.builder()
                        .prefix("refill")
                        .permission("quickshop.refill")
                        .executor(new SubCommand_Refill(plugin))
                        .build());
        registerCmd(
                CommandContainer.builder()
                        .prefix("silentempty")
                        .hidden(true)
                        .permission("quickshop.empty")
                        .executor(new SubCommand_SilentEmpty(plugin))
                        .build());
        registerCmd(
                CommandContainer.builder()
                        .prefix("silentpreview")
                        .hidden(true)
                        .permission("quickshop.preview")
                        .executor(new SubCommand_SilentPreview(plugin))
                        .build());
        registerCmd(
                CommandContainer.builder()
                        .prefix("clean")
                        .permission("quickshop.clean")
                        .executor(new SubCommand_Clean(plugin))
                        .build());
        registerCmd(
                CommandContainer.builder()
                        .prefix("reload")
                        .permission("quickshop.reload")
                        .executor(new SubCommand_Reload(plugin))
                        .build());
        registerCmd(
                CommandContainer.builder()
                        .prefix("about")
                        .permission("quickshop.about")
                        .executor(new SubCommand_About(plugin))
                        .build());
        registerCmd(
                CommandContainer.builder()
                        .prefix("debug")
                        .permission("quickshop.debug")
                        .executor(new SubCommand_Debug(plugin))
                        .build());
        registerCmd(
                CommandContainer.builder()
                        .prefix("fetchmessage")
                        .permission("quickshop.fetchmessage")
                        .executor(new SubCommand_FetchMessage())
                        .build());
        registerCmd(
                CommandContainer.builder()
                        .prefix("info")
                        .permission("quickshop.info")
                        .executor(new SubCommand_Info(plugin))
                        .build());
        registerCmd(
                CommandContainer.builder()
                        .prefix("paste")
                        .permission("quickshop.paste")
                        .executor(new SubCommand_Paste(plugin))
                        .build());
        registerCmd(
                CommandContainer.builder()
                        .prefix("staff")
                        .permission("quickshop.staff")
                        .executor(new SubCommand_Staff(plugin))
                        .build());
        registerCmd(
                CommandContainer.builder()
                        .prefix("create")
                        .permission("quickshop.create.cmd")
                        .permission("quickshop.create.sell")
                        .executor(new SubCommand_Create(plugin))
                        .build());
        registerCmd(
                CommandContainer.builder()
                        .prefix("update")
                        .hidden(true)
                        .permission("quickshop.alerts")
                        .executor(new SubCommand_Update())
                        .build());
        registerCmd(
                CommandContainer.builder()
                        .prefix("find")
                        .permission("quickshop.find")
                        .executor(new SubCommand_Find(plugin))
                        .build());
        registerCmd(
                CommandContainer.builder()
                        .prefix("supercreate")
                        .permission("quickshop.create.admin")
                        .permission("quickshop.create.sell")
                        .executor(new SubCommand_SuperCreate(plugin))
                        .build());
        registerCmd(
                CommandContainer.builder()
                        .prefix("cleanghost")
                        .permission("quickshop.cleanghost")
                        .hidden(true)
                        .executor(new SubCommand_CleanGhost(plugin))
                        .build());
        registerCmd(
                CommandContainer.builder()
                        .prefix("reset")
                        .hidden(true)
                        .permission("quickshop.reset")
                        .executor(new SubCommand_Reset(plugin))
                        .build());
        registerCmd(
                CommandContainer.builder()
                        .prefix("convertlog")
                        .hidden(true)
                        .permission("quickshop.convertlog")
                        .executor(new SubCommand_LogConvert(plugin))
                        .build());
        registerCmd(
                CommandContainer.builder()
                        .prefix("recovery")
                        .hidden(true)
                        .permission("quickshop.recovery")
                        .executor(new SubCommand_Recovery(plugin))
                        .build());
        registerCmd(
                CommandContainer.builder()
                        .prefix("export")
                        .hidden(true)
                        .permission("quickshop.export")
                        .executor(new SubCommand_Export())
                        .build());
        registerCmd(
                CommandContainer.builder()
                        .prefix("convert")
                        .hidden(true)
                        .permission("quickshop.convert")
                        .executor(new SubCommand_Convert(plugin))
                        .build());
        registerCmd(CommandContainer.builder()
                .prefix("size")
                .permission("quickshop.create.stacks")
                .permission("quickshop.create.changeamount")
                .executor(new SubCommand_Size(plugin))
                .disabledSupplier(() -> !plugin.isAllowStack())
                .disablePlaceholder(plugin.text().of("command.feature-not-enabled").forLocale())
                .build());
        registerCmd(CommandContainer.builder()
                .prefix("item")
                .permission("quickshop.create.changeitem")
                .executor(new SubCommand_Item(plugin))
                .build());
        registerCmd(CommandContainer.builder()
                .prefix("removeall")
                .selectivePermission("quickshop.removeall.other")
                .selectivePermission("quickshop.removeall.self")
                .executor(new SubCommand_RemoveAll(plugin))
                .build());
        registerCmd(CommandContainer.builder()
                .prefix("removeworld")
                .permission("quickshop.removeworld")
                .executor(new SubCommand_RemoveWorld(plugin))
                .build());
        registerCmd(CommandContainer.builder()
                .prefix("currency")
                .permission("quickshop.currency")
                .executor(new SubCommand_Currency(plugin))
                .build());
        registerCmd(CommandContainer.builder()
                .prefix("taxaccount")
                .permission("quickshop.taxaccount")
                .executor(new SubCommand_TaxAccount(plugin))
                .build());
        registerCmd(CommandContainer.builder()
                .prefix("toggledisplay")
                .permission("quickshop.toggledisplay")
                .executor(new SubCommand_ToggleDisplay(plugin))
                .build());
        registerCmd(CommandContainer.builder()
                .prefix("purge")
                .permission("quickshop.purge")
                .disabledSupplier(() -> !plugin.getConfig().getBoolean("purge.enabled"))
                .executor(new SubCommand_Purge(plugin))
                .build());
        builtInCmds.addAll(cmds);
    }

    /**
     * This is a interface to allow addons to register the subcommand into quickshop command manager.
     *
     * @param container The command container to register
     * @throws IllegalStateException Will throw the error if the prefix conflicts with a registered built-in command.
     */
    @Override
    public synchronized void registerCmd(@NotNull CommandContainer container) {
        if (cmds.contains(container)) {
            Util.debugLog("Dupe subcommand registering: " + container);
            return;
        }
        for (CommandContainer registered : cmds) {
            if (registered.getPrefix().equalsIgnoreCase(container.getPrefix()) && builtInCmds.contains(registered)) {
                throw new IllegalStateException("The subcommand prefix " + container.getPrefix() + " is already registered by QuickShop. Unregister it first to replace it.");
            }
        }
        container.bakeExecutorType();
        cmds.removeIf(commandContainer -> commandContainer.getPrefix().equalsIgnoreCase(container.getPrefix()));
        cmds.add(container);
    }

    /**
     * This is a interface to allow addons to unregister the registered/butil-in subcommand from command manager.
     *
     * @param container The command container to unregister
     */
    @Override
    public synchronized void unregisterCmd(@NotNull CommandContainer container) {
        cmds.remove(container);
        builtInCmds.remove(container);
    }

    /**
     * Gets a list contains all registered commands
     *
     * @return All registered commands.
     */
    @Override
    @NotNull
    public List<CommandContainer> getRegisteredCommands() {
        return new ArrayList<>(this.getCmds());
    }

    @Override
    public boolean onCommand(
            @NotNull CommandSender sender,
            @NotNull Command command,
            @NotNull String commandLabel,
            @NotNull String[] cmdArg) {
        if (plugin.getBootError() != null) {
            if (cmdArg.length <= 0) {
                plugin.getBootError().printErrors(sender);
                return true;
            }
            if (!"paste".equalsIgnoreCase(cmdArg[0])) {
                plugin.getBootError().printErrors(sender);
                return true;
            }
        }
        if (sender instanceof Player && plugin.getConfig().getBoolean("effect.sound.oncommand")) {
            Player player = (Player) sender;
            ((Player) sender)
                    .playSound(player.getLocation(), Sound.ENTITY_EXPERIENCE_ORB_PICKUP, 80.0F, 1.0F);
        }

        if (cmdArg.length == 0) {
            //Handle main command
            Util.debugLog("Print help cause no args (/qs)");
            rootContainer.getExecutor().onCommand(capture(sender), commandLabel, EMPTY_ARGS);
        } else {
            //Handle subcommand
            String[] passThroughArgs = new String[cmdArg.length - 1];
            System.arraycopy(cmdArg, 1, passThroughArgs, 0, passThroughArgs.length);
            for (CommandContainer container : cmds) {
                if (!container.getPrefix().equalsIgnoreCase(cmdArg[0])) {
                    continue;
                }
                if (container.isDisabled() || (container.getDisabledSupplier() != null && container.getDisabledSupplier().get())) {
                    MsgUtil.sendDirectMessage(sender, container.getDisableText(sender));
                    return true;
                }
                if (!isAdapt(container, sender)) {
                    plugin.text().of(sender, "command-type-mismatch", container.getExecutorType().getSimpleName()).send();
                    return true;
                }
                List<String> requirePermissions = container.getPermissions();
                List<String> selectivePermissions = container.getSelectivePermissions();
                if (!checkPermissions(sender, commandLabel, passThroughArgs, requirePermissions, SimpleCommandManager.PermissionType.REQUIRE, SimpleCommandManager.Action.EXECUTE)) {
                    plugin.text().of(sender, "no-permission").send();
                    return true;
                }
                if (!checkPermissions(sender, commandLabel, passThroughArgs, selectivePermissions, SimpleCommandManager.PermissionType.SELECTIVE, SimpleCommandManager.Action.EXECUTE)) {
                    plugin.text().of(sender, "no-permission").send();
                    return true;
                }

                Util.debugLog("Execute container: " + container.getPrefix() + " - " + cmdArg[0]);
                container.getExecutor().onCommand(capture(sender), commandLabel, passThroughArgs);
                return true;
            }
            Util.debugLog("All checks failed, print helps");
            rootContainer.getExecutor().onCommand(capture(sender), commandLabel, passThroughArgs);
        }
        return true;
    }

    /**
     * Method for capturing generic type
     */
    private <T1, T2 extends T1> T2 capture(T1 type) {
        return (T2) type;
    }

    private boolean checkPermissions(CommandSender sender, String commandLabel, String[] cmdArg, List<String> permissionList, SimpleCommandManager.PermissionType permissionType, SimpleCommandManager.Action action) {
        if (permissionList == null || permissionList.isEmpty()) {
            return true;
        }
        if (permissionType == SimpleCommandManager.PermissionType.REQUIRE) {
            for (String requirePermission : permissionList) {
                if (requirePermission != null
                        && !requirePermission.isEmpty()
                        && !QuickShop.getPermissionManager().hasPermission(sender, requirePermission)) {
                    Util.debugLog(
                            "Sender "
                                    + sender.getName()
                                    + " trying " + action.getName() + " the command: "
                                    + commandLabel
                                    + " "
                                    + Util.array2String(cmdArg)
                                    + ", but no permission "
                                    + requirePermission);
                    return false;
                }
            }
            return true;
        } else {
            for (String selectivePermission : permissionList) {
                if (selectivePermission != null && !selectivePermission.isEmpty()) {
                    if (QuickShop.getPermissionManager().hasPermission(sender, selectivePermission)) {
                        return true;
                    }
                }
            }
            Util.debugLog(
                    "Sender "
                            + sender.getName()
                            + " trying " + action + " the command: "
                            + commandLabel
                            + " "
                            + Util.array2String(cmdArg)
                            + ", but does no have one of those permissions: "
                            + permissionList);
            return false;
        }
    }


    private boolean isAdapt(CommandContainer container, CommandSender sender) {
        return container.getExecutorType().isInstance(sender);
    }

    @Override
    public @Nullable List<String> onTabComplete(
            @NotNull CommandSender sender,
            @NotNull Command command,
            @NotNull String commandLabel,
            @NotNull String[] cmdArg) {
        // No args, it shouldn't happened
        if (plugin.getBootError() != null) {
            return Collections.emptyList();
        }
        if (sender instanceof Player && plugin.getConfig().getBoolean("effect.sound.ontabcomplete")) {
            Player player = (Player) sender;
            ((Player) sender).playSound(player.getLocation(), Sound.BLOCK_DISPENSER_FAIL, 80.0F, 1.0F);
        }
        if (cmdArg.length <= 1) {
            //If no args or one args passed, return the sub command list matching
            final List<String> candidate = new ArrayList<>();

            String firstArg = cmdArg.length > 0 ? cmdArg[0] : "";
            for (CommandContainer container : cmds) {
                if (!container.getPrefix().regionMatches(true, 0, firstArg, 0, firstArg.length())) {
                    continue;
                }

                final List<String> requirePermissions = container.getPermissions();
                final List<String> selectivePermissions = container.getSelectivePermissions();
                if (!checkPermissions(sender, commandLabel, EMPTY_ARGS, requirePermissions, SimpleCommandManager.PermissionType.REQUIRE, SimpleCommandManager.Action.TAB_COMPLETE)) {
                    continue;
                }
                if (!checkPermissions(sender, commandLabel, EMPTY_ARGS, selectivePermissions, SimpleCommandManager.PermissionType.SELECTIVE, SimpleCommandManager.Action.TAB_COMPLETE)) {
                    continue;
                }
                if (!container.isHidden() && !(container.isDisabled() || (container.getDisabledSupplier() != null && container.getDisabledSupplier().get()))) {
                    candidate.add(container.getPrefix());
                }
            }
            return candidate;
        } else {
            // If two args passed, tab-completing the subcommand args
            String[] passThroughArgs = new String[cmdArg.length - 1];
            System.arraycopy(cmdArg, 1, passThroughArgs, 0, passThroughArgs.length);
            for (CommandContainer container : cmds) {
                if (!container.getPrefix().regionMatches(true, 0, cmdArg[0], 0, cmdArg[0].length())) {
                    continue;
                }
                if (!isAdapt(container, sender)) {
                    return Collections.emptyList();
                }
                List<String> requirePermissions = container.getPermissions();
                List<String> selectivePermissions = container.getSelectivePermissions();
                if (!checkPermissions(sender, commandLabel, passThroughArgs, requirePermissions, SimpleCommandManager.PermissionType.REQUIRE, SimpleCommandManager.Action.TAB_COMPLETE)) {
                    return Collections.emptyList();
                }
                if (!checkPermissions(sender, commandLabel, passThroughArgs, selectivePermissions, SimpleCommandManager.PermissionType.SELECTIVE, SimpleCommandManager.Action.TAB_COMPLETE)) {
                    return Collections.emptyList();
                }
                Util.debugLog("Tab-complete container: " + container.getPrefix());
                return container.getExecutor().onTabComplete(capture(sender), commandLabel, passThroughArgs);

            }
            return Collections.emptyList();
        }
    }

    private enum Action {
        EXECUTE("execute"),
        TAB_COMPLETE("tab-complete");
        final String name;

        Action(String name) {
            this.name = name;
        }

        public String getName() {
            return name;
        }
    }

    enum PermissionType {
        REQUIRE,
        SELECTIVE
    }
}
