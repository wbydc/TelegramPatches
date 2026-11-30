/*
 * Copyright 2026 HushTelegram contributors
 * https://github.com/SysAdminDoc/HushTelegram
 */
package app.morphe.patches.telegram.misc.theme

import app.morphe.patcher.patch.BytecodePatchContext
import app.morphe.patcher.patch.PatchException
import app.morphe.patcher.patch.bytecodePatch
import app.morphe.patches.telegram.misc.extension.EXTENSION_PACKAGE
import app.morphe.patches.telegram.misc.extension.patchLog
import app.morphe.patches.telegram.misc.extension.telegramExtensionPatch
import app.morphe.patches.telegram.misc.extension.writeStub
import app.morphe.patches.telegram.misc.localcontrols.controlBody
import app.morphe.patches.telegram.misc.localcontrols.controlHook
import app.morphe.patches.telegram.misc.localcontrols.controlShape
import app.morphe.patches.telegram.misc.localcontrols.controlSingle
import app.morphe.patches.telegram.misc.localcontrols.requireReachable
import app.morphe.util.call
import app.morphe.util.namedRegisters
import app.morphe.util.names.tgMutableClassDefBy
import com.android.tools.smali.dexlib2.AccessFlags
import com.android.tools.smali.dexlib2.Opcode
import com.android.tools.smali.dexlib2.iface.Method

internal const val TELEGRAM_THEME = "$EXTENSION_PACKAGE/settings/TelegramTheme;"

/**
 * Theme.getColor(key, isDefault, ignoreAnimation), however R8 orders its parameters: the theme's
 * only static int answer that takes an int, a boolean and a boolean array and returns what its one
 * (SparseIntArray, int, boolean[]) lookup says about the colors in use.
 */
internal fun BytecodePatchContext.themeGetColor(theme: String): Method {
    val methods = tgMutableClassDefBy(theme).methods
    val lookup = methods.filter { method ->
        AccessFlags.STATIC.isSet(method.accessFlags) && method.returnType == "I" &&
            method.parameterTypes.map { it.toString() } == listOf("Landroid/util/SparseIntArray;", "I", "[Z")
    }.controlSingle("theme color lookup")
    val getColor = methods.filter { method ->
        val body = method.controlBody()
        AccessFlags.STATIC.isSet(method.accessFlags) && method.returnType == "I" &&
            method.parameterTypes.map { it.toString() }.sorted() == listOf("I", "Z", "[Z") &&
            body.indices.any { i ->
                body[i].opcode == Opcode.INVOKE_STATIC && body[i].call()?.let { it.name == lookup.name && it.definingClass == theme } == true &&
                    body.getOrNull(i + 1)?.opcode == Opcode.MOVE_RESULT && body.getOrNull(i + 2)?.opcode == Opcode.RETURN &&
                    body[i + 2].namedRegisters() == body[i + 1].namedRegisters()
            }
    }.controlSingle("theme getColor")
    controlShape(AccessFlags.PUBLIC.isSet(getColor.accessFlags), "the theme getColor can't be called from outside Telegram's theme code")
    requireReachable("${getColor.definingClass}->${getColor.name}(${getColor.parameterTypes.joinToString("")})I", static = true)

    return getColor
}

/**
 * The settings screen and its dialogs draw in Telegram's own theme (T-010): they ask Telegram's
 * key lookup for a theme file key's id and its getColor for the color the current theme gives it.
 * Part of wbydc patches settings, which every selection carries, and it doesn't stop patching when
 * a build moves either one: the screen keeps its own dark colors then.
 */
internal val themeColorsPatch = bytecodePatch {
    dependsOn(telegramExtensionPatch)

    execute {
        controlHook(TELEGRAM_THEME, "keyId", listOf("Ljava/lang/String;"), "I")
        controlHook(TELEGRAM_THEME, "colorById", listOf("I"), "I")
        val (keyLookup, getColor) = try {
            val reader = themeFileReader()
            themeKeyLookup(reader) to themeGetColor(reader.definingClass)
        } catch (moved: PatchException) {
            patchLog.warning("Settings look: ${moved.message}. wbydc patches settings keep their own dark colors " +
                "instead of Telegram's theme.")
            return@execute
        }
        writeStub(TELEGRAM_THEME, "keyId", 1, """
            invoke-static {p0}, $keyLookup
            move-result p0
            return p0
        """)
        // The key goes where getColor takes its int; the flag and the isDefault array stay false and null.
        val arguments = getColor.parameterTypes.mapIndexed { at, type ->
            if (type.toString() == "I") "move v$at, p0" else "const/4 v$at, 0x0"
        }
        val registers = getColor.parameterTypes.indices.joinToString(", ") { "v$it" }
        writeStub(TELEGRAM_THEME, "colorById", getColor.parameterTypes.size + 1, """
            ${arguments.joinToString("\n")}
            invoke-static {$registers}, ${getColor.definingClass}->${getColor.name}(${getColor.parameterTypes.joinToString("")})I
            move-result v0
            return v0
        """)
    }
}
