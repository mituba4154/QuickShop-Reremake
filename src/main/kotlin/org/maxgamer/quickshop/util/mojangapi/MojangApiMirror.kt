package org.maxgamer.quickshop.util.mojangapi

interface MojangApiMirror {
    /**
     * https://launchermeta.mojang.com
     */
    val launcherMetaRoot: String

    /**
     * https://resources.download.minecraft.net
     */
    val resourcesDownloadRoot: String

    /**
     * https://libraries.minecraft.net
     */
    val librariesRoot: String
}
