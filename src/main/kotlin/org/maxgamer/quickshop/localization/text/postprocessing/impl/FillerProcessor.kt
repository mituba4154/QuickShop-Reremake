/*
 * This file is a part of project QuickShop, the name is FillerProcessor.kt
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

package org.maxgamer.quickshop.localization.text.postprocessing.impl

import net.md_5.bungee.api.chat.BaseComponent
import org.bukkit.command.CommandSender
import org.maxgamer.quickshop.api.localization.text.postprocessor.PostProcessor
import org.maxgamer.quickshop.util.MsgUtil
import org.maxgamer.quickshop.util.TextSplitter

class FillerProcessor : PostProcessor {
    override fun process(text: String, sender: CommandSender?, vararg args: Any?): String {
        var hit = false
        val strings = Array(args.size) { i ->
            when (val arg = args[i]) {
                is String -> arg
                is Array<*> -> if (arg.isArrayOf<BaseComponent>()) {
                    check(!hit) { "Only one BaseComponent[] can be applied into text" }
                    hit = true
                    @Suppress("UNCHECKED_CAST")
                    TextSplitter.bakeComponent(arg as Array<BaseComponent>)
                } else {
                    arg.toString()
                }

                else -> arg.toString()
            }
        }
        return MsgUtil.fillArgs(text, *strings)
    }
}
