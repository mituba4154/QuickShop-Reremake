/*
 * This file is a part of project QuickShop, the name is ConfigCommentUpdater.kt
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

package org.maxgamer.quickshop.util.config

import org.maxgamer.quickshop.QuickShop
import org.maxgamer.quickshop.util.holder.QuickShopInstanceHolder
import java.io.File
import java.io.InputStream
import java.nio.charset.StandardCharsets
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.util.UUID
import java.util.logging.Level

/**
 * A node based yaml comment updater
 *
 * @author sandtechnology
 */
class ConfigCommentUpdater(
    plugin: QuickShop,
    private val builtInConfig: InputStream,
    private val externalConfig: File
) : QuickShopInstanceHolder(plugin) {

    fun updateComment() {
        var hasBackup = false
        var hasWrite = false
        //Make a backup first
        val backupFile = externalConfig.toPath().parent.resolve("config-" + UUID.randomUUID() + "-bak.yml")
        try {
            Files.copy(externalConfig.toPath(), backupFile, StandardCopyOption.REPLACE_EXISTING)
            hasBackup = true
            //Read the built-in files
            val builtInContent = builtInConfig.bufferedReader(StandardCharsets.UTF_8).readLines()
            //Start reading built-in config file comment
            val pathMarker = PathMarker()
            val key2CommentsMap = LinkedHashMap<String, MutableSet<String>>()
            val pendingComment = LinkedHashSet<String>()
            for (s in builtInContent) {
                //Trimmed for easy identify
                val trimmedStr = s.trim()
                //Just keep the only one empty line for per comment
                if (trimmedStr.isEmpty()) {
                    pendingComment.add("")
                    continue
                }
                //Detecting comment
                if (trimmedStr.startsWith("#")) {
                    pendingComment.add(s)
                } else if (pathMarker.parseRawInput(s)) {
                    //Detecting key and parsing to path, then merge or add comment in map
                    key2CommentsMap.getOrPut(pathMarker.path) { LinkedHashSet() }.addAll(pendingComment)
                    pendingComment.clear()
                }
            }
            // 旧実装は末尾コメント用の集合を登録直後に空にして使い回していたため、実際に末尾へ出力されるのは
            // 同梱設定に末尾コメントがある場合の「更新対象ファイル末尾のコメント・空行」だった。出力を変えないよう同じ挙動を保つ。
            val hasFooter = pendingComment.isNotEmpty()
            pendingComment.clear()

            //Reading file need to be updated
            val externalContent = Files.readAllLines(externalConfig.toPath())
            val output = ArrayList<String>(externalContent.size)
            //Offset for adding comment
            var offset = 0
            for ((i, s) in externalContent.withIndex()) {
                //Parsing comment for file need to be updated
                if (s.isEmpty() || s.trim().startsWith("#")) {
                    pendingComment.add(s)
                    offset--
                    continue
                }
                //Add content for keys or configuration value
                output.add(s)
                //Got a valid key
                if (pathMarker.parseRawInput(s)) {
                    //Get the comments in build-in path with the same node (empty if not existed) and merge that
                    pendingComment.addAll(key2CommentsMap[pathMarker.path].orEmpty())
                    for (comment in pendingComment) {
                        //Add comment just in the key was inserted
                        //Base on offset:
                        // Index    Value
                        //   0    foo: value
                        // ↓ ↓ ↓ ↓ ↓ ↓ ↓ ↓ ↓ ↓
                        //====================
                        // Index    Value
                        //   0    # comment
                        //   1    foo: value
                        output.add(i + offset, comment)
                        offset++
                    }
                    //clear after added
                    pendingComment.clear()
                }
            }

            //Add footer comment
            if (hasFooter) {
                output.addAll(pendingComment)
            }

            //Write updated file
            hasWrite = true
            Files.write(externalConfig.toPath(), output, StandardCharsets.UTF_8)
            //Delete backup
            Files.deleteIfExists(backupFile)
        } catch (e: Throwable) {
            if (hasBackup && hasWrite) {
                plugin.logger.log(Level.WARNING, "Failed to update comment for config.yml, rollback...", e)
                try {
                    Files.copy(backupFile, externalConfig.toPath(), StandardCopyOption.REPLACE_EXISTING)
                } catch (ex: Throwable) {
                    plugin.logger.log(Level.WARNING, "Failed to rollback config.yml! Please rollback it manually by renaming " + backupFile.fileName + " to config.yml!", ex)
                }
            } else {
                plugin.logger.log(Level.WARNING, "Failed to update comment for config.yml, no changes taken.", e)
            }
        }
    }

    private class PathMarker {
        private val nodes = mutableListOf(HEADER)
        private var pathDepth = 0

        /**
         * Parse the raw yaml line input
         *
         * @param str the raw yaml line input
         * @return if a path parsed
         */
        fun parseRawInput(str: String): Boolean {
            val trimmedStr = str.trim()
            if (trimmedStr.startsWith("#") || !(trimmedStr.contains(": ") || trimmedStr.endsWith(":"))) {
                return false
            }
            val pathDepthNow = str.takeWhile { it == ' ' }.length
            val nodeStr = trimmedStr.split(":", limit = 2)[0]
            if (nodeStr.isEmpty()) {
                return false
            }
            when {
                pathDepthNow > pathDepth -> nodes.add(nodeStr)
                pathDepthNow < pathDepth -> {
                    repeat(pathDepth - pathDepthNow) { removeNode() }
                    nodes.add(nodeStr)
                }

                else -> replaceNode(nodeStr)
            }
            pathDepth = pathDepthNow
            return true
        }

        /**
         * Replace current node
         */
        private fun replaceNode(nodeStr: String) {
            if (nodes.isNotEmpty()) {
                nodes[nodes.size - 1] = nodeStr
            } else {
                // "" node
                nodes.add(nodeStr)
            }
        }

        /**
         * Remove current node
         */
        private fun removeNode() {
            if (nodes.isNotEmpty()) {
                nodes.removeAt(nodes.size - 1)
            }
        }

        /**
         * Get current path (Like foo.bar)
         */
        val path: String
            get() = nodes.joinToString(".")
    }

    private companion object {
        val HEADER = "HEAD-" + UUID.randomUUID()
    }
}
