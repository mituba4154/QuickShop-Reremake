/*
 * This file is a part of project QuickShop, the name is Timer.kt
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

package org.maxgamer.quickshop.util

/**
 * Simple Timer for QuickShop to calc time passed (timestamp based)
 *
 * @author Ghost_chu
 */
class Timer {
    private var startTime: Long = 0

    /**
     * Create a empty timer, use setTimer to start
     */
    constructor()

    /**
     * Create a empty timer, auto start if autoStart is true
     *
     * @param autoStart Auto set the timer
     */
    constructor(autoStart: Boolean) {
        if (autoStart) {
            start()
        }
    }

    /**
     * Create a empty time, use the param to init the startTime.
     *
     * @param startTime New startTime
     */
    constructor(startTime: Long) {
        this.startTime = startTime
    }

    /**
     * Return how long time running when timer set. THIS NOT WILL DESTORY AND STOP THE TIMER
     */
    val passedTime: Long
        get() = System.currentTimeMillis() - startTime

    /**
     * Return how long time running when timer set and destory the timer.
     *
     * @return time
     */
    fun stopAndGetTimePassed(): Long {
        val time = passedTime
        startTime = 0
        return time
    }

    /**
     * Start the timer. Time Unit: ms
     */
    fun start() {
        startTime = System.currentTimeMillis()
    }

    // 経過時間は等価性に含めない（Lombok 版と同じ）
    override fun equals(other: Any?): Boolean =
        this === other || (other is Timer && startTime == other.startTime)

    override fun hashCode(): Int = startTime.hashCode()

    override fun toString(): String = "Timer(startTime=$startTime, passedTime=$passedTime)"
}
