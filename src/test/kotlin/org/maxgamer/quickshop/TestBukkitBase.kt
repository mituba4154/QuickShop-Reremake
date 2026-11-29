package org.maxgamer.quickshop

import be.seeseemelk.mockbukkit.MockBukkit
import org.bukkit.Bukkit
import org.bukkit.World
import org.junit.jupiter.api.AfterAll
import org.junit.jupiter.api.BeforeAll
import org.junit.jupiter.api.Tag

/**
 * Bukkit API を使うテストの基底クラス。
 *
 * 実行時の環境が必要なテストはこれを継承する。
 */
@Tag("legacy-mockbukkit")
abstract class TestBukkitBase {
    companion object {
        @JvmStatic
        @BeforeAll
        fun setUp() {
            MockBukkit.mock()
            System.getProperties().setProperty("org.maxgamer.quickshop.util.envcheck.skip.POTENTIAL_INFECTION_CHARACTERISTICS_CHECK", "true")
            MockBukkit.load(QuickShop::class.java)
        }

        @JvmStatic
        @AfterAll
        fun tearDown() {
            MockBukkit.unmock()
        }

        /** 取引などワールドを必要とする処理に使うワールド */
        @JvmStatic
        fun testWorld(): World = Bukkit.getWorlds().firstOrNull()
            ?: checkNotNull(MockBukkit.getMock()) { "MockBukkit is not mocked" }.addSimpleWorld("world")
    }
}
