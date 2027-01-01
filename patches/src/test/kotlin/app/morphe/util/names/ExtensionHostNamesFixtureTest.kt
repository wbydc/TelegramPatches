/*
 * Copyright 2026 HushTelegram contributors
 * https://github.com/SysAdminDoc/HushTelegram
 */
package app.morphe.util.names

import app.morphe.ExtensionDex
import app.morphe.FixtureDex
import app.morphe.Fixtures
import app.morphe.PatchContexts
import app.morphe.patcher.patch.BytecodePatchContext
import com.android.tools.smali.dexlib2.AccessFlags
import com.android.tools.smali.dexlib2.Opcode
import com.android.tools.smali.dexlib2.iface.ClassDef
import com.android.tools.smali.dexlib2.iface.Method
import com.android.tools.smali.dexlib2.iface.instruction.ReferenceInstruction
import com.android.tools.smali.dexlib2.iface.reference.StringReference
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

private const val MESSAGES_CONTROLLER = "Lorg/telegram/messenger/MessagesController;"
private const val USER_CONFIG = "Lorg/telegram/messenger/UserConfig;"

/** What may hold `TLRPC$` on its own: the names themselves, and a search that compares it with a source name. */
private val KNOW_THE_OUTER_CLASS = setOf(HOST_NAMES, "Lapp/hushtelegram/extension/telegram/misc/SearchHost;")
private const val MESSAGES_SEARCH = "Lorg/telegram/tgnet/TLRPC\$TL_messages_search;"

/** What every API object and request extends; R8 keeps their names. */
private val API_ROOTS = setOf("Lorg/telegram/tgnet/TLObject;", "Lorg/telegram/tgnet/TLMethod;")

/** What the extension reaches by reflection, answered with each declared build's own names. */
class ExtensionHostNamesFixtureTest {
    /**
     * Per build: the row lines the extension needs for MessagesController, UserConfig and one inlined
     * string, and from 13.5 for an API class R8 renamed and one it merged with others.
     */
    private val expected = mapOf(
        "74941" to listOf(
            "m ra7 getInstance (I) w1",
            "f lte selectedAccount w0",
            "r string PushReactText 7f0fdd22",
            "c soc TLRPC\$TL_user",
            "c w3c TLRPC\$TL_inputMessagesFilterVoice 7",
        ),
        "74219" to listOf(
            "m d97 getInstance (I) s1",
            "f e7c selectedAccount t0",
            "r string PushReactText 7f0fdd91",
        ),

        "22790" to listOf(
            "m hl8 getInstance (I) I1",
            "f mce selectedAccount L0",
            "r string PushReactText 7f0fd817",
        ),
    )

    @Test
    fun `the extension asks each build for its own names`() {
        for (build in Fixtures.declaredBuilds()) {
            val hosts = FixtureDex.classes(build, setOf(MESSAGES_CONTROLLER, USER_CONFIG)).values
            val context = PatchContexts.of((ExtensionDex.classes() + hosts).distinctBy { it.type })
            val table = TelegramNames.of(context)
            val name = "${build.name} (${table.build})"
            val rows = context.giveExtensionHostNames()
            val lines = rows.lines().filter(String::isNotEmpty)

            if (table.isIdentity) {
                assertEquals("$name: a build that kept its names gets no rows", "", rows)
                continue
            }
            for (line in expected.getValue(table.build)) {
                assertTrue("$name: rows hold \"$line\"", line in lines)
            }
            assertTrue("$name: every row is a class, member, field or resource", lines.all { it[0] in "cmfr" && it[1] == ' ' })
            assertEquals("$name: no row repeats", lines.size, lines.toSet().size)

            assertEquals("$name: HostNames.table() answers the rows", rows, answer(context))

            val strings = extensionStrings(context)
            val stale = strings.filter { text ->
                (text.startsWith("org.telegram.messenger.") || text.startsWith("org.telegram.tgnet.")) &&
                    table.type("L" + text.replace('.', '/') + ";") != "L" + text.replace('.', '/') + ";"
            }
            assertEquals("$name: no class name the build renamed is left in the extension", emptyList<String>(), stale)
            assertEquals("$name: an API class name put together at run time goes through HostNames", KNOW_THE_OUTER_CLASS,
                ExtensionDex.classes().filter { type -> type.methods.any { "org.telegram.tgnet.TLRPC\$" in constStrings(it) } }.map { it.type }.toSet())
            assertTrue("$name: the extension names MessagesController by the build's name",
                table.type(MESSAGES_CONTROLLER).removePrefix("L").removeSuffix(";").replace('/', '.') in strings)
        }
    }

    /** `HostNames.newApi` picks the constructor by this: one that takes the selector, or one that takes nothing. */
    @Test
    fun `an API class has a selector in the table exactly where the build's constructor takes one`() {
        for (build in Fixtures.declaredBuilds()) {
            val table = FixtureDex.namedBy(build) { TelegramNames.current() }
            val merged = table.classFwd.filterKeys { table.selector(it) != null }.values.toSet()

            val selected = FixtureDex.classesWhere(build, { true }) { method ->
                method.name == "<init>" && method.parameterTypes.map(CharSequence::toString) == listOf("B") &&
                    method.definingClass in table.classFwd.values && table.origType(method.definingClass).startsWith(TelegramNames.API_PACKAGE)
            }.map { it.type }.toSet()

            val readable = FixtureDex.classes(build, merged).values.filter { type -> type.fields.any { it.name == "a" && it.type == "B" } }.map { it.type }.toSet()

            assertEquals(build.name, merged, selected)
            assertEquals("${build.name}: an object keeps its selector where HostNames reads it", merged, readable)
        }
    }

    /** 13.5 drops most API classes' own constructor; the runtime's reflection needs it on the ones it makes and nowhere else. */
    @Test
    fun `only an API class the extension makes, and its parents, get a constructor back`() {
        for (build in Fixtures.declaredBuilds()) {
            val table = FixtureDex.namedBy(build) { TelegramNames.current() }
            val api = FixtureDex.classes(build, table.classFwd.filterKeys { it.startsWith(TelegramNames.API_PACKAGE) }.values.toSet() + API_ROOTS)
            val named = ExtensionDex.classes().flatMap { type -> type.methods.flatMap(::constStrings) }
                .flatMap { listOf(it, "org.telegram.tgnet.TLRPC\$$it") }.toSet()
            val context = PatchContexts.of((ExtensionDex.classes() + api.values).distinctBy { it.type })

            context.giveExtensionHostNames()

            val restored = api.values.filter { stock -> !stock.startsPlain() && context.tgMutableClassDefBy(stock.type).startsPlain() }
            val made = restored.filter { table.origType(it.type).removePrefix("L").removeSuffix(";").replace('/', '.') in named }
            val parents = made.flatMap { type -> generateSequence(type) { api[it.superclass] } }
            val apiObjects = restored.filter { type -> generateSequence(type) { api[it.superclass] }.any { it.type == API_ROOTS.first() } }
            assertEquals("${build.name}: nobody asked for these", emptyList<String>(), (restored - made.toSet() - parents.toSet()).map { table.origType(it.type) })
            assertEquals("${build.name}: these aren't API objects", emptyList<String>(), (restored - apiObjects.toSet()).map { table.origType(it.type) })
            assertEquals("${build.name}: these can't have one", emptyList<String>(),
                restored.filter { AccessFlags.INTERFACE.isSet(it.accessFlags) || AccessFlags.ENUM.isSet(it.accessFlags) }.map { table.origType(it.type) })
            assertTrue("${build.name}: TLRPC\$TL_messages_search starts plain", context.tgMutableClassDefBy(MESSAGES_SEARCH).startsPlain())
        }
    }

    private fun ClassDef.startsPlain() = methods.any { it.name == "<init>" && it.parameterTypes.isEmpty() }

    private fun answer(context: BytecodePatchContext): String? {
        val host = context.tgMutableClassDefBy(HOST_NAMES)
        val table = host.methods.single { it.name == "table" && it.parameterTypes.isEmpty() }
        return table.implementation!!.instructions.firstNotNullOfOrNull { instruction ->
            if (instruction.opcode == Opcode.CONST_STRING || instruction.opcode == Opcode.CONST_STRING_JUMBO) {
                ((instruction as ReferenceInstruction).reference as StringReference).string
            } else {
                null
            }
        }
    }

    private fun extensionStrings(context: BytecodePatchContext): Set<String> {
        val types = ArrayList<String>()
        context.classDefForEach { if (it.type.startsWith("Lapp/hushtelegram/extension/")) types += it.type }
        val strings = HashSet<String>()
        for (type in types) for (method in context.tgMutableClassDefBy(type).methods) strings += constStrings(method)
        return strings
    }

    private fun constStrings(method: Method): List<String> = method.implementation?.instructions?.toList().orEmpty()
        .filter { it.opcode == Opcode.CONST_STRING || it.opcode == Opcode.CONST_STRING_JUMBO }
        .map { ((it as ReferenceInstruction).reference as StringReference).string }
}
