package org.maxgamer.quickshop.util.mojangapi

class MojangApiMcbbsApiMirror : MojangApiMirror {
    override val launcherMetaRoot: String = "https://download.mcbbs.net"
    override val resourcesDownloadRoot: String = "https://download.mcbbs.net/assets"
    override val librariesRoot: String = "https://download.mcbbs.net/maven"
}
