/*
 * This file is a part of project QuickShop, the name is EconomyLock.kt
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

package org.maxgamer.quickshop.economy

import java.util.concurrent.TimeUnit
import java.util.concurrent.locks.ReentrantLock
import java.util.function.Supplier

/**
 * 外部経済プロバイダーへの残高照会・入出金を直列化するロック。
 *
 * Vault/Reserve/TNE などの実装はスレッド安全とは限らないが、Folia では複数のリージョンスレッドから
 * 同時に取引が走る。QuickShop 自身の呼び出しを直列化し、残高確認と引き落としの間に別の取引が
 * 割り込まないようにする。再入可能なので、取引全体を囲んだ内側で個別呼び出しを重ねてもよい。
 *
 * プロバイダーが別スレッドの完了を同期待機する実装でもデッドロックしないよう、取得は時間制限付き。
 * 制限を超えた場合は呼び出しを行わず、失敗として扱う。
 */
object EconomyLock {
    private const val TIMEOUT_SECONDS = 10L
    private val lock = ReentrantLock()

    /**
     * ロックを取得して [action] を実行する。取得できなかった場合は [onTimeout] の結果を返す。
     */
    @JvmStatic
    fun <T> withLock(action: Supplier<T>, onTimeout: Supplier<T>): T {
        val acquired = try {
            lock.tryLock(TIMEOUT_SECONDS, TimeUnit.SECONDS)
        } catch (interrupted: InterruptedException) {
            Thread.currentThread().interrupt()
            false
        }
        if (!acquired) {
            return onTimeout.get()
        }
        try {
            return action.get()
        } finally {
            lock.unlock()
        }
    }
}
