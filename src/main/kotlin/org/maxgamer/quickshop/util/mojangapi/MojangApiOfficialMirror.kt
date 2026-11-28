package org.maxgamer.quickshop.util.mojangapi

class MojangApiOfficialMirror : MojangApiMirror {
    override val launcherMetaRoot: String = "https://launchermeta.mojang.com"
    override val resourcesDownloadRoot: String = "https://resources.download.minecraft.net"
    override val librariesRoot: String = "https://libraries.minecraft.net"
}
