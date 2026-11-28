/*
 * This file is a part of project QuickShop, the name is FabledIntegration.java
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

package org.maxgamer.quickshop.integration.fabledskyblock;

import org.bukkit.Location;
import org.bukkit.OfflinePlayer;
import org.bukkit.entity.Player;
import org.bukkit.plugin.Plugin;
import org.jetbrains.annotations.NotNull;
import org.maxgamer.quickshop.QuickShop;
import org.maxgamer.quickshop.api.integration.IntegrateStage;
import org.maxgamer.quickshop.api.integration.IntegrationStage;
import org.maxgamer.quickshop.integration.AbstractQSIntegratedPlugin;
import org.maxgamer.quickshop.util.reload.ReloadResult;
import org.maxgamer.quickshop.util.reload.ReloadStatus;

import java.lang.reflect.Method;
import java.util.HashSet;
import java.util.Locale;
import java.util.Set;
import java.util.logging.Level;

@IntegrationStage(loadStage = IntegrateStage.onEnableAfter)
public class FabledIntegration extends AbstractQSIntegratedPlugin {

    private boolean ignoreDisabledWorlds;
    private boolean whitelist;
    private final Method getIslandManager;
    private final Method getIslandAtLocation;
    private final Method getRole;
    private volatile Set<String> islandRoles = Set.of();

    public FabledIntegration(QuickShop plugin) {
        super(plugin);
        Plugin fabled = plugin.getServer().getPluginManager().getPlugin(getName());
        if (fabled == null || !fabled.isEnabled()) {
            throw new IllegalStateException("FabledSkyblock must be enabled");
        }
        try {
            Class<?> api = loadApi(fabled.getClass().getClassLoader());
            getIslandManager = api.getMethod("getIslandManager");
            getIslandAtLocation = getIslandManager.getReturnType().getMethod("getIslandAtLocation", Location.class);
            Class<?> island = getIslandAtLocation.getReturnType();
            getRole = findRoleMethod(island);
        } catch (ReflectiveOperationException exception) {
            throw new IllegalStateException("Unsupported FabledSkyblock API", exception);
        }
        plugin.getReloadManager().register(this);
        loadConfiguration();
        registerListener();
    }


    private void loadConfiguration() {
        ignoreDisabledWorlds = plugin.getConfig().getBoolean("integration.fabledskyblock.ignore-disabled-worlds");
        whitelist = plugin.getConfig().getBoolean("integration.fabledskyblock.whitelist-mode");
        Set<String> supportedRoles = new HashSet<>();
        for (Object role : getRole.getReturnType().getEnumConstants()) {
            supportedRoles.add(((Enum<?>) role).name());
        }
        Set<String> allowedRoles = new HashSet<>();
        for (String role : plugin.getConfig().getStringList("integration.fabledskyblock.create")) {
            String normalized = role.toUpperCase(Locale.ROOT);
            if (supportedRoles.contains(normalized)) {
                allowedRoles.add(normalized);
            } else {
                plugin.getLogger().warning("Invalid FabledSkyblock setting role in config: " + role);
            }
        }
        islandRoles = Set.copyOf(allowedRoles);
    }

    private static Class<?> loadApi(ClassLoader loader) throws ClassNotFoundException {
        try {
            return Class.forName("com.songoda.skyblock.api.SkyBlockAPI", true, loader);
        } catch (ClassNotFoundException ignored) {
            return Class.forName("com.craftaro.skyblock.api.SkyBlockAPI", true, loader);
        }
    }

    private static Method findRoleMethod(Class<?> island) throws NoSuchMethodException {
        Method role;
        try {
            role = island.getMethod("getRole", OfflinePlayer.class);
        } catch (NoSuchMethodException ignored) {
            role = island.getMethod("getRole", Player.class);
        }
        if (!role.getReturnType().isEnum()) {
            throw new NoSuchMethodException("FabledSkyblock getRole must return an enum");
        }
        return role;
    }

    private Object findIsland(Location location) throws ReflectiveOperationException {
        return getIslandAtLocation.invoke(getIslandManager.invoke(null), location);
    }

    /**
     * Return the integrated plugin name.
     * For example, Residence
     *
     * @return integrated plugin
     */
    @Override
    public @NotNull String getName() {
        return "FabledSkyblock";
    }

    /**
     * Check if a player can create shop here
     *
     * @param player   the player want to create shop
     * @param location shop location
     * @return If you can create shop here
     */
    @Override
    public boolean canCreateShopHere(@NotNull Player player, @NotNull Location location) {
        try {
            Object island = findIsland(location);
            if (island == null) {
                return whitelist;
            }
            Object role = getRole.invoke(island, player);
            return role instanceof Enum<?> value && islandRoles.contains(value.name());
        } catch (ReflectiveOperationException exception) {
            plugin.getLogger().log(Level.WARNING, "FabledSkyblock shop permission check failed", exception);
            return false;
        }
    }

    /**
     * Check if a player can trade with shop here
     *
     * @param player   the player want to trade with shop
     * @param location shop location
     * @return If you can trade with shop here
     */
    @Override
    public boolean canTradeShopHere(@NotNull Player player, @NotNull Location location) {
        try {
            return findIsland(location) != null || ignoreDisabledWorlds;
        } catch (ReflectiveOperationException exception) {
            plugin.getLogger().log(Level.WARNING, "FabledSkyblock shop permission check failed", exception);
            return false;
        }
    }

    /**
     * Check if a player can delete a shop here
     *
     * @param player   the player want to delete the shop
     * @param location shop location
     * @return If you can delete the shop here
     */
    @Override
    public boolean canDeleteShopHere(@NotNull Player player, @NotNull Location location) {
        return canCreateShopHere(player, location);
    }

    /**
     * Loading logic
     * Execute Stage defined by IntegrationStage
     */
    @Override
    public void load() {

    }

    /**
     * Unloding logic
     * Will execute when Quickshop unloading
     */
    @Override
    public void unload() {

    }

    @Override
    public ReloadResult reloadModule() throws Exception {
        loadConfiguration();
        return ReloadResult.builder().status(ReloadStatus.SUCCESS).build();
    }
}
