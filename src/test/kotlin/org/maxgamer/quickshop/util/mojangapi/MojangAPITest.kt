/*
 * This file is a part of project QuickShop, the name is MojangAPITest.kt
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

package org.maxgamer.quickshop.util.mojangapi

import org.junit.jupiter.api.Assertions
import org.junit.jupiter.api.Test
import org.maxgamer.quickshop.TestBukkitBase

/**
 * ミラーごとにメタデータとアセット索引を実際に取得できるか確かめる（ネットワークを使う）。
 */
abstract class AbstractMojangAPITest(private val mirror: () -> MojangApiMirror) : TestBukkitBase() {
    @Test
    fun testMojangMetaApi() {
        val metaData = MojangAPI(mirror()).getMetaAPI("1.16.5").get()
        Assertions.assertTrue(metaData.isPresent)
        Assertions.assertFalse(metaData.get().isEmpty())
    }

    @Test
    fun testMojangAssetsApi() {
        val assetsAPI = MojangAPI(mirror()).getAssetsAPI("1.16.5")
        Assertions.assertTrue(assetsAPI.isAvailable)
        val assetsFileData = assetsAPI.gameAssetsFile
        Assertions.assertTrue(assetsFileData.isPresent)
        Assertions.assertFalse(assetsFileData.get().content.isEmpty())
        Assertions.assertFalse(assetsFileData.get().id.isEmpty())
        Assertions.assertFalse(assetsFileData.get().sha1.isEmpty())
    }
}

class MojangAPITest : AbstractMojangAPITest(::MojangApiOfficialMirror)

class MojangAPITest_BMCLAPI : AbstractMojangAPITest(::MojangApiBmclApiMirror)

class MojangAPITest_MCBBSAPI : AbstractMojangAPITest(::MojangApiMcbbsApiMirror)
