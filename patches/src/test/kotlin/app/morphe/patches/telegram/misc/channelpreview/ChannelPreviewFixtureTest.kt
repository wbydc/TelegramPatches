/*
 * Copyright 2026 HushTelegram contributors
 * https://github.com/SysAdminDoc/HushTelegram
 */
package app.morphe.patches.telegram.misc.channelpreview

import app.morphe.ExtensionDex
import app.morphe.FixtureDex
import app.morphe.Fixtures
import app.morphe.PatchContexts
import app.morphe.patcher.patch.BytecodePatchContext
import app.morphe.patcher.patch.PatchException
import app.morphe.patches.telegram.misc.extension.PatchLogCapture
import app.morphe.patches.telegram.misc.extension.SETTINGS_STATUS
import app.morphe.patches.telegram.misc.extension.localRegisterCount
import app.morphe.patches.telegram.misc.localcontrols.controlBody
import app.morphe.patches.telegram.misc.localcontrols.controlRef
import app.morphe.patches.telegram.misc.localcontrols.controlString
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

/** The invite check's answer handler, the chat screen and its base, LaunchActivity and the request classes. */
class ChannelPreviewFixtureTest {
    private fun Instruction.shape() = listOf(if (opcode == Opcode.GOTO_16 || opcode == Opcode.GOTO_32) Opcode.GOTO else opcode,
        namedRegisters(), origRef())

    private fun hosts(build: File, withChatScreen: Boolean = true): List<ClassDef> {
        val handlers = FixtureDex.classesWhere(build, { true }) { m ->
            m.controlBody().any { it.opcode == Opcode.INSTANCE_OF && it.controlRef() == "Lorg/telegram/tgnet/TLRPC\$TL_chatInvitePeek;" }
        }
        val screens = if (!withChatScreen) emptyList() else FixtureDex.classesWhere(build, { true }) { m ->
            m.origName == "onFragmentCreate" && m.controlBody().any { it.controlString() == "scrollToTopOnResume" }
        }
        val named = FixtureDex.classes(build, setOf("Lorg/telegram/ui/LaunchActivity;", "Lorg/telegram/messenger/MessagesController;",
            "Lorg/telegram/tgnet/ConnectionsManager;", "Lorg/telegram/tgnet/RequestDelegate;", "Lorg/telegram/tgnet/TLObject;",
            "Lorg/telegram/tgnet/TLRPC\$Updates;", "Lorg/telegram/tgnet/TLRPC\$User;"))
        val bases = FixtureDex.classes(build, screens.mapNotNull { it.superclass }.toSet())

        return (ExtensionDex.classes() + handlers + screens + named.values + bases.values).distinctBy { it.type }
    }

    private fun status(context: BytecodePatchContext) =
        context.tgMutableClassDefBy(SETTINGS_STATUS).methods.single { it.origName == "channelPreview" }.controlBody()

    @Test fun `the invite is offered before Telegram's Join dialog, and the chat screen and the app start report in`() {
        for (build in Fixtures.declaredBuilds()) {
            val name = build.name
            val context = PatchContexts.of(hosts(build))
            val site = context.resolveChannelPreview()
            val inviteBefore = ImmutableMethod.of(site.invite).controlBody().filter { it.opcode != Opcode.NOP }
            val buildBefore = ImmutableMethod.of(site.build).controlBody()
            val destroyBefore = ImmutableMethod.of(site.destroy).controlBody()
            val startBefore = ImmutableMethod.of(site.start).controlBody()
            val doneShape = site.invite.controlBody()[site.done].shape()
            val dialogShape = site.invite.controlBody()[site.dialogAt].shape()
            val at = ImmutableMethod.of(site.invite).controlBody().take(site.dialogAt).count { it.opcode != Opcode.NOP }

            assertEquals(emptyList<String>(), PatchLogCapture.warnings { channelPreviewPatch.execute(context) })

            val invite = site.invite.controlBody().filter { it.opcode != Opcode.NOP }
            assertEquals("$name: six instructions", inviteBefore.size + 6, invite.size)
            assertEquals(listOf(Opcode.MOVE_OBJECT_FROM16, Opcode.IGET, Opcode.INVOKE_STATIC, Opcode.MOVE_RESULT, Opcode.IF_EQZ, Opcode.GOTO),
                invite.subList(at, at + 6).map { if (it.opcode == Opcode.GOTO_16 || it.opcode == Opcode.GOTO_32) Opcode.GOTO else it.opcode })
            assertEquals("$name: the handler", listOf(site.scratch, ImmutableMethod.of(site.invite).localRegisterCount()), invite[at].namedRegisters())
            assertEquals("$name: its account", site.account.toString(), invite[at + 1].controlRef())
            assertEquals(OFFER, invite[at + 2].controlRef())
            assertEquals("$name: the invite, its hash and the account", listOf(site.inviteRegister, site.hash, site.scratch),
                invite[at + 2].namedRegisters())
            assertEquals("$name: a no makes Telegram's dialog", dialogShape, invite[at + 6].shape())
            for (i in inviteBefore.indices) {
                assertEquals("$name: stock $i", inviteBefore[i].shape(), invite[if (i < at) i else i + 6].shape())
            }
            val full = site.invite.controlBody()
            val flow = ControlFlow.of(site.invite)
            val hook = full.indexOfFirst { it.controlRef() == OFFER }
            assertEquals("$name: a yes goes where the dialog would have left", doneShape, full[flow.normal[hook + 3].single()].shape())
            assertEquals("$name: a no makes the dialog", dialogShape, full[flow.normal[hook + 2].single { it != hook + 3 }].shape())

            val built = site.build.controlBody()
            assertEquals(name, buildBefore.count { it.opcode != Opcode.NOP } + 1, built.count { it.opcode != Opcode.NOP })
            assertEquals(CHAT_SHOWN, built[site.shownAt].controlRef())
            assertEquals("$name: this", listOf(ImmutableMethod.of(site.build).localRegisterCount()), built[site.shownAt].namedRegisters())
            assertEquals(name, Opcode.RETURN_OBJECT, built[site.shownAt + 1].opcode)
            val destroyed = site.destroy.controlBody()
            assertEquals(name, destroyBefore.count { it.opcode != Opcode.NOP } + 1, destroyed.count { it.opcode != Opcode.NOP })
            assertEquals(CHAT_CLOSED, destroyed[0].controlRef())
            assertEquals("$name: this", listOf(ImmutableMethod.of(site.destroy).localRegisterCount()), destroyed[0].namedRegisters())
            val started = site.start.controlBody()
            assertEquals(name, startBefore.count { it.opcode != Opcode.NOP } + 1, started.count { it.opcode != Opcode.NOP })
            assertEquals(STARTED, started[0].controlRef())

            val runtime = context.tgMutableClassDefBy(CHANNEL_PREVIEW).methods
            fun stub(method: String) = runtime.single { it.origName == method }.controlBody()
            assertEquals("Lorg/telegram/tgnet/RequestDelegate;", stub("requestDelegate").first().controlRef())
            val send = stub("sendRequest").single { it.controlRef()?.startsWith("Lorg/telegram/tgnet/ConnectionsManager;->sendRequest(") == true }
            assertEquals("$name: the caller's flags reach sendRequest", 4, send.namedRegisters().last())
            assertEquals(1L, (status(context).first() as WideLiteralInstruction).wideLiteral)
        }
    }

    @Test fun `a build whose chat screen can't be found refuses before changing anything`() {
        for (build in Fixtures.declaredBuilds()) {
            val name = build.name
            val context = PatchContexts.of(hosts(build, withChatScreen = false))
            val before = status(context).map { it.opcode }

            assertThrows(PatchException::class.java) { channelPreviewPatch.execute(context) }

            assertEquals("$name: the switch stays off", before, status(context).map { it.opcode })
        }
    }
}
