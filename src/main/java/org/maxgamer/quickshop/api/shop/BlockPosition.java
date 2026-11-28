// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) QuickShop-Reremake contributors

package org.maxgamer.quickshop.api.shop;

import org.bukkit.Location;

public record BlockPosition(int x, int y, int z, String world) {
    public static BlockPosition of(Location location) {
        return new BlockPosition(location.getBlockX(), location.getBlockY(), location.getBlockZ(),
                location.getWorld().getName());
    }
}
