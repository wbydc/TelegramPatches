/*
 * Copyright 2026 HushTelegram contributors
 * https://github.com/SysAdminDoc/HushTelegram
 */
package app.morphe.patches.telegram.misc.restrictions

import app.morphe.ExtensionDex
import app.morphe.FixtureDex
import app.morphe.Fixtures
import app.morphe.PatchContexts
import app.morphe.patches.telegram.misc.extension.PatchLogCapture
import app.morphe.patches.telegram.misc.extension.SETTINGS_STATUS
import app.morphe.patches.telegram.misc.localcontrols.controlBody
import app.morphe.patches.telegram.misc.localcontrols.controlRef
import app.morphe.util.ControlFlow
import app.morphe.util.namedRegisters
import com.android.tools.smali.dexlib2.Opcode
import com.android.tools.smali.dexlib2.iface.instruction.WideLiteralInstruction
import com.android.tools.smali.dexlib2.immutable.ImmutableClassDef
import com.android.tools.smali.dexlib2.immutable.ImmutableMethod
import org.junit.Assert.assertEquals
import org.junit.Test
import app.morphe.util.names.origRef
import app.morphe.util.names.origDefiningClass
import app.morphe.util.names.origName
import app.morphe.util.names.tgMutableClassDefBy

/** Telegram's restriction reason lookup and the runtime. */
class ShowRestrictedFixtureTest {
    @Test fun `the extension answers first and a no runs Telegram's own lookup`() {
        for (build in Fixtures.declaredBuilds()) {
            val name = build.name
            val hosts = FixtureDex.classesWhere(build, { true }) { it.origDefiningClass == MESSAGES_CONTROLLER }.map(ImmutableClassDef::of)
            val context = PatchContexts.of(ExtensionDex.classes() + hosts)
            val reason = context.resolveShowRestricted()
            val old = ImmutableMethod.of(reason)
            assertEquals(emptyList<String>(), PatchLogCapture.warnings { showRestrictedPatch.execute(context) })

            val before = old.controlBody()
            val after = reason.controlBody()
            assertEquals("$name: five instructions", before.size + 5, after.size)
            assertEquals("$RESTRICTIONS->ignore()Z", after[0].controlRef())
            assertEquals(listOf(Opcode.MOVE_RESULT, Opcode.IF_EQZ, Opcode.CONST_4, Opcode.RETURN_OBJECT),
                after.subList(1, 5).map { it.opcode })
            assertEquals(listOf(0), after[1].namedRegisters())
            assertEquals("$name: the answer is null", 0L, (after[3] as WideLiteralInstruction).wideLiteral)
            val flow = ControlFlow.of(reason)
            assertEquals("$name: a no runs the stock lookup", listOf(3, 5), flow.normal[2].sorted())
            for (i in before.indices) {
                assertEquals("$name: stock $i", listOf(before[i].opcode, before[i].namedRegisters(), before[i].origRef()),
                    listOf(after[i + 5].opcode, after[i + 5].namedRegisters(), after[i + 5].origRef()))
            }
            val status = context.tgMutableClassDefBy(SETTINGS_STATUS).methods.single { it.origName == "showRestricted" }.controlBody()
            assertEquals(1L, (status.first() as WideLiteralInstruction).wideLiteral)
        }
    }
}
