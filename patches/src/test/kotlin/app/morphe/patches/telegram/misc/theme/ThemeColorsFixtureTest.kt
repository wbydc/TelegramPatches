/*
 * Copyright 2026 HushTelegram contributors
 * https://github.com/SysAdminDoc/HushTelegram
 */
package app.morphe.patches.telegram.misc.theme

import app.morphe.ExtensionDex
import app.morphe.FixtureDex
import app.morphe.Fixtures
import app.morphe.PatchContexts
import app.morphe.patches.telegram.misc.extension.PatchLogCapture
import app.morphe.patches.telegram.misc.localcontrols.controlBody
import app.morphe.patches.telegram.misc.localcontrols.controlRef
import app.morphe.patches.telegram.misc.localcontrols.controlString
import app.morphe.util.call
import app.morphe.util.names.inTelegramPackage
import app.morphe.util.names.origName
import app.morphe.util.names.origReturnType
import app.morphe.util.names.tgMutableClassDefBy
import com.android.tools.smali.dexlib2.Opcode
import com.android.tools.smali.dexlib2.iface.ClassDef
import com.android.tools.smali.dexlib2.immutable.ImmutableClassDef
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * The settings screen's theme colors on each declared build: the key stub calls the lookup the
 * theme file reader puts every color under, and the color stub calls getColor with the key in its
 * int and nothing in the rest.
 */
class ThemeColorsFixtureTest {
    @Test
    fun `both theme stubs call Telegram's own lookup and getColor on each declared build`() {
        for (build in Fixtures.declaredBuilds()) {
            val name = build.name
            val context = PatchContexts.of(ExtensionDex.classes() + hosts(build))
            val reader = context.themeFileReader()
            val lookup = context.themeKeyLookup(reader)
            val getColor = context.themeGetColor(reader.definingClass)

            val warnings = PatchLogCapture.warnings { themeColorsPatch.execute(context) }

            val stubs = context.tgMutableClassDefBy(TELEGRAM_THEME).methods
            val key = stubs.single { it.origName == "keyId" }.controlBody()
            val color = stubs.single { it.origName == "colorById" }.controlBody()
            val call = color.single { it.opcode == Opcode.INVOKE_STATIC }
            assertEquals("$name: no warning", emptyList<String>(), warnings)
            assertEquals(listOf(Opcode.INVOKE_STATIC, Opcode.MOVE_RESULT, Opcode.RETURN), key.map { it.opcode })
            assertEquals("$name: the key stub calls the reader's lookup", lookup.toString(), key[0].controlRef())
            assertEquals("$name: the color stub calls getColor",
                "${getColor.definingClass}->${getColor.name}(${getColor.parameterTypes.joinToString("")})I", call.controlRef())
            assertEquals("$name: the key goes in the int, the rest are zero",
                getColor.parameterTypes.map { if (it.toString() == "I") Opcode.MOVE else Opcode.CONST_4 },
                color.takeWhile { it.opcode != Opcode.INVOKE_STATIC }.map { it.opcode })
        }
    }

    @Test
    fun `a build without the theme reader patches on and keeps the screen's own colors`() {
        val context = PatchContexts.of(ExtensionDex.classes())

        val warnings = PatchLogCapture.warnings { themeColorsPatch.execute(context) }

        val key = context.tgMutableClassDefBy(TELEGRAM_THEME).methods.single { it.origName == "keyId" }.controlBody()
        assertEquals(1, warnings.size)
        assertTrue(warnings.single(), warnings.single().startsWith("Settings look:"))
        assertEquals("the key stub still answers -1", listOf(Opcode.CONST_4, Opcode.RETURN), key.map { it.opcode })
    }

    /** The theme file reader's classes and the owner of each String-to-int lookup it calls. */
    private fun hosts(build: File): List<ClassDef> {
        val readers = FixtureDex.classesWhere(build, { true }) { method -> method.controlBody().any { it.controlString() == "WLS=" } }
        val lookups = readers.flatMap { it.methods }.filter { it.origReturnType == SPARSE_INT_ARRAY }.flatMap { it.controlBody() }
            .mapNotNull { it.call() }.filter { it.origReturnType == "I" && it.parameterTypes.map { p -> p.toString() } == listOf("Ljava/lang/String;") }
            .map { it.definingClass }.filter { it.inTelegramPackage("Lorg/telegram/") }.toSet()

        return (readers + FixtureDex.classes(build, lookups).values).associateBy { it.type }.values.map(ImmutableClassDef::of)
    }
}
