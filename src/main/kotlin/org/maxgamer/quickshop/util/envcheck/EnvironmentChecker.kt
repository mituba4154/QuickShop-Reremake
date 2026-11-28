/*
 * This file is a part of project QuickShop, the name is EnvironmentChecker.kt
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

package org.maxgamer.quickshop.util.envcheck

import org.bukkit.Bukkit
import org.maxgamer.quickshop.QuickShop
import org.maxgamer.quickshop.api.shop.AbstractDisplayItem
import org.maxgamer.quickshop.shop.VirtualDisplayItem
import org.maxgamer.quickshop.util.Util
import java.io.IOException
import java.lang.reflect.Method
import java.net.URISyntaxException
import java.nio.file.Path
import java.util.Locale
import java.util.logging.Level
import java.util.zip.ZipFile

class EnvironmentChecker(private val plugin: QuickShop) {
    private val tests = ArrayList<Method>()
    val reportMaker = SecurityReport()

    init {
        registerTests(javaClass) //register self
    }

    /**
     * Register tests to QuickShop EnvChecker
     *
     * @param clazz The class contains test
     */
    fun registerTests(clazz: Class<*>) {
        clazz.declaredMethods.forEach(::registerTest)
    }

    /**
     * Register test to QuickShop EnvChecker
     *
     * @param method The test method
     */
    fun registerTest(method: Method) {
        if (method.getAnnotation(EnvCheckEntry::class.java) == null) {
            return
        }
        if (method.returnType != ResultContainer::class.java) {
            plugin.logger.warning("Failed loading EncCheckEntry [${method.name}]: Illegal test returns")
            return
        }
        tests.add(method)
    }

    fun run(stage: EnvCheckEntry.Stage): ResultReport {
        tests.sortBy { it.getAnnotation(EnvCheckEntry::class.java).priority }

        val results = LinkedHashMap<EnvCheckEntry, ResultContainer>()
        val properties = System.getProperties()
        var gResult = CheckResult.PASSED
        for (declaredMethod in tests) {
            var result = CheckResult.PASSED
            // 前のテストの結果を引き継がないよう、テストごとに初期化する
            var executeResult: ResultContainer? = null
            try {
                val envCheckEntry = declaredMethod.getAnnotation(EnvCheckEntry::class.java)
                if (envCheckEntry.stage.none { it == stage }) {
                    Util.debugLog("Skip test: ${envCheckEntry.name}: Except stage: ${envCheckEntry.stage.contentToString()} Current stage: $stage")
                    continue
                }
                if (!properties.containsKey("org.maxgamer.quickshop.util.envcheck.skip." + envCheckEntry.name.uppercase(Locale.ROOT).replace(" ", "_"))) {
                    val executed = declaredMethod.invoke(this) as ResultContainer
                    executeResult = executed
                    if (executed.result.ordinal > result.ordinal) { //set bad result if its worse than the latest one.
                        result = executed.result
                    }
                } else {
                    result = CheckResult.SKIPPED
                }
                val message = executeResult?.resultMessage
                var skipAllTest = false
                when (result) {
                    CheckResult.SKIPPED -> {
                        plugin.logger.info("[SKIP] ${envCheckEntry.name}")
                        Util.debugLog("Runtime check [${envCheckEntry.name}] has been skipped (Startup Flag).")
                    }

                    CheckResult.PASSED -> if (Util.isDevEdition() || Util.isDevMode()) {
                        plugin.logger.info("[OK] ${envCheckEntry.name}")
                        Util.debugLog("[Pass] ${envCheckEntry.name}: $message")
                    }

                    CheckResult.WARNING -> {
                        plugin.logger.warning("[WARN] ${envCheckEntry.name}: $message")
                        Util.debugLog("[Warning] ${envCheckEntry.name}: $message")
                    }

                    CheckResult.STOP_WORKING -> {
                        //It's okay, QuickShop should continue executing checks to collect more data.
                        //And show user all errors at once.
                        plugin.logger.warning("[STOP] ${envCheckEntry.name}: $message")
                        Util.debugLog("[Stop-Freeze] ${envCheckEntry.name}: $message")
                    }

                    CheckResult.DISABLE_PLUGIN -> {
                        plugin.logger.warning("[FATAL] ${envCheckEntry.name}: $message")
                        Util.debugLog("[Fatal-Disable] ${envCheckEntry.name}: $message")
                        skipAllTest = true //We need to disable the plugin NOW! Some HUGE exception is happening here, hurry up!
                    }

                    CheckResult.KILL_SERVER -> {
                        plugin.logger.warning("[FATAL] ${envCheckEntry.name}: $message")
                        Util.debugLog("[Fatal-Kill] ${envCheckEntry.name}: $message")
                        skipAllTest = true
                    }
                }
                results[envCheckEntry] = executeResult
                    ?: ResultContainer(CheckResult.SKIPPED, "Startup flag mark this check should be skipped.")
                if (result.ordinal > gResult.ordinal) { //set bad result if its worse than the latest one.
                    gResult = result
                }
                if (skipAllTest) {
                    break
                }
            } catch (e: Exception) {
                plugin.logger.log(Level.WARNING, "Failed to execute EnvCheckEntry [${declaredMethod.name}]: Exception thrown out without getting caught. Something went wrong!", e)
                plugin.logger.warning("[FAIL] ${declaredMethod.name}")
            }
        }
        return ResultReport(gResult, results)
    }

    val isOutdatedJvm: Boolean
        get() {
            val jvmVersion = System.getProperty("java.version") //Use java version not jvm version.
            val majorVersion = jvmVersion.split('.').first()
            return try {
                majorVersion.toInt() < 16 //Target JDK/JRE version
            } catch (_: NumberFormatException) {
                Util.debugLog("Failed to parse jvm major version to check: $majorVersion")
                false
            }
        }

    @EnvCheckEntry(name = "Plugin Manifest Check", priority = 1, stage = [EnvCheckEntry.Stage.ON_LOAD, EnvCheckEntry.Stage.ON_ENABLE])
    fun manifestCheck(): ResultContainer {
        val mainClass = plugin.description.main
        if (mainClass != "org.maxgamer.quickshop.QuickShop") {
            reportMaker.manifestModified(plugin.description)
            plugin.logger.warning("ALERT: Detected main class has been modified!")
            plugin.logger.warning("Should be: org.maxgamer.quickshop.QuickShop")
            plugin.logger.warning("Actually: $mainClass")
            return ResultContainer(CheckResult.KILL_SERVER, "Failed to validate main class! Security may be compromised!")
        }
        return ResultContainer(CheckResult.PASSED, "Check passed.")
    }

    @EnvCheckEntry(name = "Potential Infection Characteristics Check", priority = 1, stage = [EnvCheckEntry.Stage.ON_LOAD, EnvCheckEntry.Stage.ON_ENABLE])
    fun potentialCheck(): ResultContainer {
        try {
            ZipFile(Path.of(javaClass.protectionDomain.codeSource.location.toURI()).toFile()).use { zipFile ->
                var found = false
                for (entry in zipFile.entries()) {
                    if (entry.name.startsWith("javassist") || entry.name.startsWith(".")) {
                        found = true
                        reportMaker.potentialInfected(entry)
                        plugin.logger.log(Level.WARNING, "Potential Infection Detected:")
                        plugin.logger.log(Level.WARNING, "File: " + entry.name)
                        plugin.logger.log(Level.WARNING, "CRC: " + entry.crc)
                        plugin.logger.log(Level.WARNING, "Time: " + entry.time)
                    }
                }
                if (found) {
                    plugin.logger.log(Level.WARNING, "ALERT: QuickShop detected Potential Infection, this jar may already infected by malware, stop the server and create full server backup immediately, run virus scan and contact the QuickShop support if you need!")
                    return ResultContainer(CheckResult.KILL_SERVER, "Potential Infection detected, Killing server process...")
                }
            }
        } catch (e: IOException) {
            return unreadableJar(e)
        } catch (e: URISyntaxException) {
            return unreadableJar(e)
        }
        return ResultContainer(CheckResult.PASSED, "Check passed.")
    }

    private fun unreadableJar(e: Exception): ResultContainer {
        // 自身の jar を読めないだけ（稼働中の差し替え・開発環境のクラスディレクトリ等）でサーバーを停止しない
        plugin.logger.log(Level.WARNING, "QuickShop could not read its own jar to scan it. This may be caused by replacing or deleting QuickShop's jar while the server is running.", e)
        return ResultContainer(CheckResult.WARNING, "Could not scan the QuickShop jar; the infection check was skipped.")
    }

    @EnvCheckEntry(name = "Java Runtime Environment Version Test", priority = 1, stage = [EnvCheckEntry.Stage.ON_ENABLE])
    fun jrevTest(): ResultContainer {
        if (isOutdatedJvm) {
            val jvmWarning = """
                |
                |============================================================
                |    Warning! You're running an outdated version of Java!
                |============================================================
                |* QuickShop will stop being compatible with your current Java version in the future!
                |*
                |* You should schedule a Java upgrade on your server,
                |* because we will drop support for any Java versions lower than Java 16.
                |*
                |* That means:
                |* 1) Future QuickShop builds will no longer work on your server.
                |* 2) No support for QuickShop builds that run on outdated Java versions will be given.
                |*
                |* Why:
                |* 1) We don't want to keep compatibility with outdated software
                |*    and systems. As Paper upgraded, we did too.
                |* 2) Java is downward compatible, so most legacy (Java 8+) Plugins should still work.
                |* 3) Newer Java APIs allow accessing resources and processing them
                |*    faster than before, meaning a performance improvement.
                |*
                |* What should I do?
                |* You should update your server's Java version
                |* as soon as you can to Java 16 or higher.
                |*
                |* Most plugins can run on Java 16+ without problems
                |* unless their code is really outdated.
                |* If a Plugin is not compatible with Java 16 and the developer
                |* doesn't update it, then you should replace them.
                |*
                |* You can get Java 16 here:
                |* https://www.oracle.com/java/technologies/javase-downloads.html
                |*
                |""".trimMargin() + "* Current Java version: ${System.getProperty("java.version")}"
            plugin.logger.warning(jvmWarning)
            Thread.sleep(5000)
            return ResultContainer(CheckResult.WARNING, "Unsupported outdated JRE version detected.")
        }
        return ResultContainer(CheckResult.PASSED, "Java is up-to-date: " + System.getProperty("java.version"))
    }

    //Forge server detect - Arclight
    val isForgeBasedServer: Boolean
        get() = Util.isClassAvailable("net.minecraftforge.server.ServerMain") ||
                Util.isClassAvailable("net.minecraftforge.fml.loading.ModInfo")

    //Nobody really make it right!?
    val isFabricBasedServer: Boolean
        get() = Util.isClassAvailable("net.fabricmc.loader.launch.knot.KnotClient")

    @EnvCheckEntry(name = "ModdedServer Based Test", priority = 4)
    fun moddedBasedTest(): ResultContainer {
        var triggered = false
        if (isForgeBasedServer) {
            plugin.logger.warning("WARN: QuickShop is not designed and tested for Forge!")
            plugin.logger.warning("WARN: Use at you own risk!.")
            plugin.logger.warning("WARN: No support will be given!")
            triggered = true
        }
        if (isFabricBasedServer) {
            plugin.logger.warning("WARN: QuickShop is not designed and tested for Fabric!")
            plugin.logger.warning("WARN: Use at you own risk!.")
            plugin.logger.warning("WARN: No support will be given!")
            triggered = true
        }
        if (triggered) {
            return ResultContainer(CheckResult.WARNING, "No support will be given to modded servers.")
        }
        return ResultContainer(CheckResult.PASSED, "Server is unmodified.")
    }

    @EnvCheckEntry(name = "Virtual DisplayItem Support Test", priority = 7)
    fun virtualDisplaySupportTest(): ResultContainer {
        val available = Bukkit.getPluginManager().isPluginEnabled("packetevents") && VirtualDisplayItem.isPacketEventsReady()
        AbstractDisplayItem.setNotSupportVirtualItem(!available)
        if (!available) {
            return ResultContainer(CheckResult.WARNING, "PacketEvents is not installed or not initialized, so virtual display items are disabled and shops use real item entities instead. Install PacketEvents to enable virtual display items.")
        }
        return ResultContainer(CheckResult.PASSED, "PacketEvents is ready, virtual display items are available.")
    }

    @EnvCheckEntry(name = "Minecraft Version", priority = 9)
    fun gamerVersionSupportTest(): ResultContainer {
        val version = Bukkit.getMinecraftVersion()
        // 対応範囲外でも起動は拒否せず警告に留める（ビルド番号やパッチ番号は固定しない）
        if (!SUPPORTED_VERSION.matches(version)) {
            return ResultContainer(CheckResult.WARNING, "This build targets Minecraft 1.20 to 26.3 and has not been tested on $version. QuickShop will keep running, but some features may not work.")
        }
        return ResultContainer(CheckResult.PASSED, "Minecraft $version")
    }

    @EnvCheckEntry(name = "End of life Test", priority = Int.MAX_VALUE, stage = [EnvCheckEntry.Stage.ON_ENABLE])
    fun eolTest(): ResultContainer {
        if (plugin.gameVersion.isEndOfLife) {
            return ResultContainer(CheckResult.WARNING, "End Of Life! This Minecraft version no-longer receive QuickShop future updates! You won't receive any updates from QuickShop, think about upgrading!")
        }
        return ResultContainer(CheckResult.PASSED, "Passed checks")
    }

    private companion object {
        val SUPPORTED_VERSION = Regex("""1\.(20|21)(\.\d+)?|26\.[1-3](\.\d+)?""")
    }
}
