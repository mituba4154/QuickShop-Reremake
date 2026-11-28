/*
 * This file is a part of project QuickShop, the name is LogWatcher.kt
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

package org.maxgamer.quickshop.watcher

import org.apache.commons.compress.compressors.gzip.GzipCompressorOutputStream
import org.apache.commons.compress.compressors.gzip.GzipParameters
import org.maxgamer.quickshop.QuickShop
import java.io.BufferedOutputStream
import java.io.File
import java.io.FileOutputStream
import java.io.FileWriter
import java.io.IOException
import java.io.PrintWriter
import java.nio.file.Files
import java.nio.file.Path
import java.time.Instant
import java.time.ZoneId
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.util.concurrent.ConcurrentLinkedQueue
import java.util.logging.Level

/**
 * qs.log への書き込み。ログはどのスレッドからでも積め、[run] でまとめて書き出す。
 */
class LogWatcher(plugin: QuickShop, log: File) : Runnable, AutoCloseable {
    private val logs = ConcurrentLinkedQueue<String>()
    private var printWriter: PrintWriter? = null

    init {
        try {
            var deleteFailed = false
            if (!log.exists()) {
                log.createNewFile()
            } else if (log.length() / 1024f / 1024f > plugin.config.getDouble("logging.file-size")) {
                deleteFailed = !archive(plugin, log)
            }
            // 削除できなかった場合は上書き、それ以外は追記
            printWriter = PrintWriter(FileWriter(log, !deleteFailed))
        } catch (exception: IOException) {
            plugin.logger.log(Level.SEVERE, "Could not create the log file!", exception)
        }
    }

    /** 大きくなったログを logs/ へ gzip で退避する。元ファイルを作り直せたら true */
    private fun archive(plugin: QuickShop, log: File): Boolean {
        val logPath = plugin.dataFolder.toPath().resolve("logs")
        Files.createDirectories(logPath)
        // 使われていない名前を探す
        var index = 1
        var targetPath: Path
        do {
            targetPath = logPath.resolve(ZonedDateTime.now().format(LOG_FILE_FORMATTER) + "-" + index + ".log.gz")
            index++
        } while (Files.exists(targetPath))
        Files.createFile(targetPath)
        val parameters = GzipParameters().apply { filename = log.name }
        GzipCompressorOutputStream(BufferedOutputStream(FileOutputStream(targetPath.toFile())), parameters).use { output ->
            Files.copy(log.toPath(), output)
            output.finish()
            if (log.delete()) {
                log.createNewFile()
                return true
            }
            return false
        }
    }

    @Synchronized
    override fun close() {
        val writer = printWriter ?: return
        run()
        writer.close()
        printWriter = null
    }

    fun log(log: String) {
        logs.add("[" + DATETIME_FORMATTER.format(Instant.now()) + "] " + log)
    }

    @Synchronized
    override fun run() {
        // 初期化に失敗した場合は書き出さない
        val writer = printWriter ?: return
        while (true) {
            val log = logs.poll() ?: break
            writer.println(log)
        }
        writer.flush()
    }

    private companion object {
        val DATETIME_FORMATTER: DateTimeFormatter =
            DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss.SSS").withZone(ZoneId.systemDefault())
        val LOG_FILE_FORMATTER: DateTimeFormatter =
            DateTimeFormatter.ofPattern("yyyy-MM-dd").withZone(ZoneId.systemDefault())
    }
}
