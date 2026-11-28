package org.maxgamer.quickshop.util.envcheck

import org.bukkit.plugin.PluginDescriptionFile
import org.maxgamer.quickshop.util.Util
import java.util.zip.ZipEntry

class SecurityReport {
    private val buffer = StringBuffer()

    fun potentialInfected(zipEntry: ZipEntry) {
        buffer.append("Potential Infected: ")
            .append("name=").append(zipEntry.name).append(", ")
            .append("crc=").append(zipEntry.crc).append(", ")
            .append("time=").append(zipEntry.time).append(", ")
            .append("method=").append(zipEntry.method).append("\n")
    }

    fun manifestModified(desc: PluginDescriptionFile) {
        buffer.append("Invalid Plugin Description: ")
            .append("name=").append(desc.name).append(", ")
            .append("main=").append(desc.main).append(", ")
            .append("libraries=[").append(Util.list2String(desc.libraries)).append("], ")
            .append("provides=[").append(Util.list2String(desc.provides)).append("]\n")
    }

    fun bake(): String = """
        |=============================
        |  QuickShop Security Report
        |=============================
        |Description:
        |    QuickShop detected self jar has been modified.
        |
        |What that mean:
        |    It usually mean the jar has been infected by malware and cannot be trusted.
        |    Make sure you download the jar from the release page of the distribution you trust.
        |    Any other sources is untrusted and may provide a infected jar.
        |
        |I downloaded QuickShop from a trusted source, why I still see this:
        |    As far as we know, some malware like "L10" have ability to infect other jars that installed on your server.
        |    So clean jar can be infect when you installed on infected server.
        |
        |What should I do:
        |    Backup your server immediately, execute virus scan with regular anti-malware software and Spigot Anti-Malware tool.
        |    You can download SAMT here: https://www.spigotmc.org/resources/spigot-anti-malware.64982/
        |
        |Could this be a false positive:
        |    Basically not.
        |
        |Can I disable this noisy check:
        |    No, you can't.
        |
        |----------------------------------
        |Important information related to this issue.
        |When you ask for support, please provide this paste to the support staffs:
        |
        |""".trimMargin() + buffer
}
