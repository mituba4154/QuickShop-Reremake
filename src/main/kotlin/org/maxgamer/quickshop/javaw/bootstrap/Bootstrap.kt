/*
 * This file is a part of project QuickShop, the name is Bootstrap.kt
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

package org.maxgamer.quickshop.javaw.bootstrap

import java.awt.Desktop
import java.io.IOException
import java.net.URI
import javax.swing.JOptionPane
import javax.swing.JPanel
import javax.swing.UIManager
import javax.swing.UnsupportedLookAndFeelException

/**
 * Java default bootstrap if user trying launch QuickShop directly
 *
 * pom.xml の Main-Class から参照されるため FQCN と static main を維持すること。
 *
 * @author Ghost_chu
 */
object Bootstrap {
    @JvmStatic
    fun main(args: Array<String>) {
        println("QuickShop is a Spigot plugin.")
        println("You cannot directly execute this jar file, please install it as server plugin following the tutorials.")
        println("https://www.spigotmc.org/wiki/spigot-installation.")
        if (!Desktop.isDesktopSupported()) {
            createAndShowGUI(false)
            return
        }
        try {
            val uri = URI.create("https://www.spigotmc.org/wiki/spigot-installation/#plugins")
            val desktop = Desktop.getDesktop()
            if (desktop.isSupported(Desktop.Action.BROWSE)) {
                createAndShowGUI(true)
                desktop.browse(uri)
            } else {
                createAndShowGUI(false)
            }
        } catch (e: IOException) {
            e.printStackTrace()
        }
    }

    private fun createAndShowGUI(supportBrowse: Boolean) {
        try {
            UIManager.setLookAndFeel(UIManager.getSystemLookAndFeelClassName())
        } catch (e: ClassNotFoundException) {
            e.printStackTrace()
        } catch (e: UnsupportedLookAndFeelException) {
            e.printStackTrace()
        } catch (e: IllegalAccessException) {
            e.printStackTrace()
        } catch (e: InstantiationException) {
            e.printStackTrace()
        }
        val message = if (supportBrowse) {
            "<html><body><p>QuickShop is a Spigot plugin.</p>" +
                "<p>You cannot directly execute this jar file, please install it as server plugin following the <a href=\"https://www.spigotmc.org/wiki/spigot-installation/\">tutorials</a>." +
                "<p>Press \"OK\" button to open Spigot's plugin installation tutorial.</p>" +
                "</body></html>"
        } else {
            "<html><body><p>QuickShop is a Spigot plugin.</p>" +
                "<p>You cannot directly execute this jar file, please install it as server plugin following the tutorials." +
                "<p>Please open the link https://www.spigotmc.org/wiki/spigot-installation/ in your browser to view.</p>" +
                "</body></html>"
        }
        JOptionPane.showMessageDialog(JPanel(), message, "QuickShop Alert", JOptionPane.ERROR_MESSAGE)
    }
}
