/*
 * Copyright 2026 HushTelegram contributors
 * https://github.com/SysAdminDoc/HushTelegram
 */
package app.morphe.patches.telegram.misc.maintabs

import app.morphe.ExtensionDex
import app.morphe.FixtureDex
import app.morphe.Fixtures
import app.morphe.PatchContexts
import app.morphe.patcher.patch.PatchException
import app.morphe.patches.telegram.misc.extension.PatchLogCapture
import app.morphe.patches.telegram.misc.extension.SETTINGS_STATUS
import app.morphe.patches.telegram.misc.extension.localRegisterCount
import app.morphe.patches.telegram.misc.localcontrols.controlBody
import app.morphe.patches.telegram.misc.localcontrols.controlRef
import app.morphe.util.ControlFlow
import app.morphe.util.namedRegisters
import app.morphe.util.names.origName
import app.morphe.util.names.origRef
import app.morphe.util.names.tgMutableClassDefBy
import com.android.tools.smali.dexlib2.Opcode
import com.android.tools.smali.dexlib2.iface.ClassDef
import com.android.tools.smali.dexlib2.iface.instruction.Instruction
import com.android.tools.smali.dexlib2.iface.instruction.WideLiteralInstruction
import com.android.tools.smali.dexlib2.immutable.ImmutableMethod
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

/** The main screen's tab tap and build, the account switcher's switch, and the runtime's stubs. */
class ProfileTabSwitchFixtureTest {
    private fun kind(opcode: Opcode) = if (opcode == Opcode.GOTO_16 || opcode == Opcode.GOTO_32) Opcode.GOTO else opcode
    private fun Instruction.shape() = listOf(kind(opcode), namedRegisters(), origRef())

    /** Hide Contacts tab's main screen classes, the bar's click listeners, and the extension. */
    private fun hosts(build: File, withListeners: Boolean = true): List<ClassDef> {
        val tabs = HideContactsTabFixtureTest()
        val main = tabs.hosts(build, withChatList = false)
        val screen = main.single { cls -> cls.methods.any(tabs::isMainBuild) }.type
        val listeners = if (!withListeners) emptyList() else FixtureDex.classesWhere(build, { true }) { m ->
            m.name == "onClick" && m.controlBody().any { it.opcode == Opcode.CHECK_CAST && it.controlRef() == screen }
        }
        return (ExtensionDex.classes() + main + listeners).distinctBy { it.type }
    }

    private fun status(context: app.morphe.patcher.patch.BytecodePatchContext) =
        context.tgMutableClassDefBy(SETTINGS_STATUS).methods.single { it.origName == "profileTabSwitch" }.controlBody()

    @Test fun `the tab tap asks first, the build reports the new screen, and the stubs reach Telegram's own calls`() {
        for (build in Fixtures.declaredBuilds()) {
            val name = build.name
            val context = PatchContexts.of(hosts(build))
            val site = context.resolveProfileTabSwitch()
            val tapBefore = ImmutableMethod.of(site.tap).controlBody()
            val buildBefore = ImmutableMethod.of(site.build).controlBody()
            val tapFlowBefore = ControlFlow.of(ImmutableMethod.of(site.tap))
            val castReachedFrom = tapFlowBefore.normal.indices.filter { site.castAt in tapFlowBefore.normal[it] }

            assertEquals(emptyList<String>(), PatchLogCapture.warnings { profileTabSwitchPatch.execute(context) })

            val tap = site.tap.controlBody()
            val at = site.castAt
            // The switch payload's alignment NOP comes and goes with the code's length.
            val stockCode = tapBefore.filter { it.opcode != Opcode.NOP }
            val tapCode = tap.filter { it.opcode != Opcode.NOP }
            val codeAt = tapBefore.take(at).count { it.opcode != Opcode.NOP }
            assertEquals("$name: four instructions", stockCode.size + 4, tapCode.size)
            assertEquals(listOf(Opcode.INVOKE_STATIC, Opcode.MOVE_RESULT, Opcode.IF_EQZ, Opcode.RETURN_VOID),
                tap.subList(at, at + 4).map { it.opcode })
            assertEquals(TAB_TAPPED, tap[at].controlRef())
            assertEquals("$name: the screen, the tab and its page", listOf(site.screen, site.view, site.position), tap[at].namedRegisters())
            assertEquals(name, listOf(site.answer), tap[at + 1].namedRegisters())
            assertEquals(name, Opcode.CHECK_CAST, tap[at + 4].opcode)
            val tapFlow = ControlFlow.of(site.tap)
            assertTrue("$name: a no goes on to Telegram's cast", at + 4 in tapFlow.normal[at + 2])
            for (from in castReachedFrom) {
                val moved = if (from < at) from else from + 4
                assertTrue("$name: what reached the cast reaches the hook ($from)", at in tapFlow.normal[moved])
            }
            for (i in stockCode.indices) {
                assertEquals("$name: stock tap $i", stockCode[i].shape(), tapCode[if (i < codeAt) i else i + 4].shape())
            }

            val built = site.build.controlBody()
            assertEquals("$name: one instruction", buildBefore.size + 1, built.size)
            assertEquals(SCREEN_BUILT, built[site.buildReturn].controlRef())
            val self = ImmutableMethod.of(site.build).localRegisterCount()
            assertEquals("$name: this", listOf(self), built[site.buildReturn].namedRegisters())
            assertEquals(name, Opcode.RETURN_OBJECT, built[site.buildReturn + 1].opcode)

            val runtime = context.tgMutableClassDefBy(PROFILE_TAB_SWITCH).methods
            fun stub(method: String) = runtime.single { it.origName == method }.controlBody()
            assertTrue(name, stub("page").any { it.controlRef() == site.plan.position })
            assertTrue(name, stub("profileTab").any { it.controlRef() == site.plan.tabs })
            assertEquals("$name: LaunchActivity's own instance", site.instance, stub("switchTo").first().controlRef())
            assertTrue(name, site.instance.startsWith("$LAUNCH_ACTIVITY->"))
            assertTrue(name, stub("switchTo").any { it.controlRef() == site.switchTo })
            assertTrue(name, site.switchTo.startsWith("$LAUNCH_ACTIVITY->") && site.switchTo.endsWith("(I)V"))
            assertEquals(name, listOf(site.plan.set, site.plan.mark),
                stub("select").filter { it.opcode == Opcode.INVOKE_VIRTUAL }.map { it.controlRef() })
            assertEquals(1L, (status(context).first() as WideLiteralInstruction).wideLiteral)
        }
    }

    @Test fun `a build whose tab tap can't be found refuses before changing anything`() {
        for (build in Fixtures.declaredBuilds()) {
            val name = build.name
            val context = PatchContexts.of(hosts(build, withListeners = false))
            assertTrue("$name: resolving refuses", runCatching { context.resolveProfileTabSwitch() }.exceptionOrNull() is PatchException)
            val before = status(context).map { it.opcode }

            assertThrows(PatchException::class.java) { profileTabSwitchPatch.execute(context) }

            assertEquals("$name: the switch stays off", before, status(context).map { it.opcode })
        }
    }
}
