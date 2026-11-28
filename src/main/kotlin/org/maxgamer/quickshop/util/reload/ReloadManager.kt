/*
 * This file is a part of project QuickShop, the name is ReloadManager.kt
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

package org.maxgamer.quickshop.util.reload

import java.lang.ref.WeakReference
import java.lang.reflect.Method
import java.util.Collections
import java.util.LinkedList

/**
 * ReloadManager controls modules to reloading while needed
 *
 * Register order is reloading order preventing unexpected behavior.
 */
class ReloadManager {
    private val registry: MutableList<ReloadableContainer> = Collections.synchronizedList(LinkedList())

    /**
     * Register a reloadable module into reloading registery
     *
     * @param reloadable Reloadable module
     */
    @Synchronized
    fun register(reloadable: Reloadable) {
        unregister(reloadable)
        registry.add(ReloadableContainer(WeakReference(reloadable), null))
    }

    /**
     * Register a reloadable module into reloading registery
     *
     * @param reloadMethod Reloadable module
     */
    @Synchronized
    fun register(reloadMethod: Method) {
        unregister(reloadMethod)
        registry.add(ReloadableContainer(null, reloadMethod))
    }

    /**
     * Unregister a reloadable method from reloading registry
     *
     * @param reloadMethod Reloadable module
     */
    @Synchronized
    fun unregister(reloadMethod: Method) {
        registry.removeIf { it.reloadableMethod == reloadMethod }
    }

    /**
     * Unregister a reloadable module from reloading registry
     *
     * @param reloadable Reloadable module
     */
    @Synchronized
    fun unregister(reloadable: Reloadable) {
        registry.removeIf { it.reloadable != null && it.reloadable.get() == reloadable }
    }

    /**
     * Unregister all reloadable modules that same with specific class from reloading registry
     *
     * @param clazz Class that impl reloadable
     */
    @Synchronized
    fun unregister(clazz: Class<Reloadable>) {
        registry.removeIf { container ->
            if (container.reloadable != null) {
                container.reloadable.get()?.let { clazz == it.javaClass } ?: false
            } else {
                container.reloadableMethod?.let { clazz == it.declaringClass } ?: false
            }
        }
    }

    /**
     * Reload all reloadable modules
     *
     * @return Reloading results
     */
    @Synchronized
    fun reload(): Map<ReloadableContainer, ReloadResult> = reload(null)

    /**
     * Reload all reloadable modules that equals specific class
     *
     * @param clazz The class that impl reloadable
     * @return Reloading results
     */
    @Synchronized
    fun reload(clazz: Class<Reloadable>?): Map<ReloadableContainer, ReloadResult> {
        val results = HashMap<ReloadableContainer, ReloadResult>()
        for (container in ArrayList(registry)) {
            if (clazz != null && !belongsTo(container, clazz)) {
                continue
            }
            val result = try {
                when {
                    container.reloadable != null -> container.reloadable.get()?.reloadModule() ?: run {
                        // GC 済みの登録は以後の再読み込み対象から外す
                        registry.remove(container)
                        ReloadResult(ReloadStatus.OUTDATED, "Object has been invalid", null)
                    }

                    container.reloadableMethod != null -> container.reloadableMethod.invoke(null) as ReloadResult
                    else -> ReloadResult(ReloadStatus.EXCEPTION, "Both reloadable and method not exists", null)
                }
            } catch (exception: Exception) {
                ReloadResult(ReloadStatus.EXCEPTION, "Reloading failed", exception)
            }
            results[container] = result
        }
        return results
    }

    private fun belongsTo(container: ReloadableContainer, clazz: Class<Reloadable>): Boolean {
        if (container.reloadable != null) {
            val reloadable = container.reloadable.get() ?: return false
            if (clazz != reloadable.javaClass) {
                return false
            }
        }
        val method = container.reloadableMethod
        return method == null || clazz == method.declaringClass
    }
}
