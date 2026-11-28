/*
 * This file is a part of project QuickShop, the name is PlotSquaredFlagFactory.kt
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

package org.maxgamer.quickshop.integration.plotsquared

import org.objectweb.asm.ClassWriter
import org.objectweb.asm.Opcodes.*
import java.lang.invoke.MethodHandles

/**
 * PlotSquared identifies flags by their concrete Java class. The small subclass
 * below uses its public BooleanFlag API, loaded only with the optional plugin.
 */
internal object PlotSquaredFlagFactory {
    private const val BASE = "com/plotsquared/core/plot/flag/types/BooleanFlag"
    private const val CAPTION = "Lcom/plotsquared/core/configuration/caption/Caption;"
    private const val FLAG = "Lcom/plotsquared/core/plot/flag/PlotFlag;"
    private const val CONSTRUCTOR = "(Z${CAPTION})V"
    private val constructors = mutableMapOf<String, Class<*>>()

    @Synchronized
    fun create(className: String, caption: Any, captionType: Class<*>): Any {
        val type = constructors.getOrPut(className) { defineFlag(className) }
        return type.getConstructor(Boolean::class.javaPrimitiveType, captionType).newInstance(true, caption)
    }

    private fun defineFlag(className: String): Class<*> {
        val classPath = javaClass.packageName.replace('.', '/') + "/" + className
        val writer = ClassWriter(ClassWriter.COMPUTE_MAXS)
        writer.visit(V17, ACC_PUBLIC or ACC_FINAL or ACC_SUPER, classPath, null, BASE, null)
        writer.visitField(ACC_PRIVATE or ACC_FINAL, "description", CAPTION, null, null).visitEnd()
        writer.visitMethod(ACC_PUBLIC, "<init>", CONSTRUCTOR, null, null).apply {
            visitCode()
            visitVarInsn(ALOAD, 0)
            visitVarInsn(ILOAD, 1)
            visitVarInsn(ALOAD, 2)
            visitMethodInsn(INVOKESPECIAL, BASE, "<init>", CONSTRUCTOR, false)
            visitVarInsn(ALOAD, 0)
            visitVarInsn(ALOAD, 2)
            visitFieldInsn(PUTFIELD, classPath, "description", CAPTION)
            visitInsn(RETURN)
            visitMaxs(0, 0)
            visitEnd()
        }
        writer.visitMethod(ACC_PROTECTED, "flagOf", "(Ljava/lang/Object;)$FLAG", null, null).apply {
            visitCode()
            visitTypeInsn(NEW, classPath)
            visitInsn(DUP)
            visitVarInsn(ALOAD, 1)
            visitTypeInsn(CHECKCAST, "java/lang/Boolean")
            visitMethodInsn(INVOKEVIRTUAL, "java/lang/Boolean", "booleanValue", "()Z", false)
            visitVarInsn(ALOAD, 0)
            visitFieldInsn(GETFIELD, classPath, "description", CAPTION)
            visitMethodInsn(INVOKESPECIAL, classPath, "<init>", CONSTRUCTOR, false)
            visitInsn(ARETURN)
            visitMaxs(0, 0)
            visitEnd()
        }
        writer.visitEnd()
        return MethodHandles.lookup().defineClass(writer.toByteArray())
    }
}
