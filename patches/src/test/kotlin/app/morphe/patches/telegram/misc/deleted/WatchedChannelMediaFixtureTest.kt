/*
 * Copyright 2026 HushTelegram contributors
 * https://github.com/SysAdminDoc/HushTelegram
 */
package app.morphe.patches.telegram.misc.deleted

import app.morphe.ExtensionDex
import app.morphe.FixtureDex
import app.morphe.Fixtures
import app.morphe.PatchContexts
import app.morphe.patches.telegram.misc.analytics.READS_MENU
import app.morphe.patches.telegram.misc.analytics.installReadsMenu
import app.morphe.patches.telegram.misc.analytics.readsMenuHosts
import app.morphe.patches.telegram.misc.analytics.resolveReadsMenu
import app.morphe.patches.telegram.misc.extension.EXTENSION_PACKAGE
import app.morphe.patches.telegram.misc.localcontrols.controlBody
import app.morphe.patches.telegram.misc.localcontrols.controlRef
import app.morphe.util.ControlFlow
import app.morphe.util.call
import app.morphe.util.namedRegisters
import app.morphe.util.names.origName
import app.morphe.util.names.tgMutableClassDefBy
import com.android.tools.smali.dexlib2.AccessFlags
import com.android.tools.smali.dexlib2.Opcode
import com.android.tools.smali.dexlib2.iface.instruction.Instruction
import org.junit.Assert.assertEquals
import org.junit.Test
import java.io.File

class WatchedChannelMediaFixtureTest {
    private val runtime = "$EXTENSION_PACKAGE/misc/WatchedChannelMedia;"
    private val objectType = "Ljava/lang/Object;"
    private val menuSignature = "headerMenu($objectType)V"
    private val clickSignature = "headerClick(${objectType}I)Z"

    private fun context(build: File) = PatchContexts.of(ExtensionDex.classes() + readsMenuHosts(build) +
        FixtureDex.classes(build, setOf(
            "Lorg/telegram/messenger/ChatObject;", "Lorg/telegram/tgnet/TLRPC\$Peer;",
            "Lorg/telegram/tgnet/TLRPC\$TL_messageMediaPhoto;", "Lorg/telegram/tgnet/TLRPC\$TL_messageMediaDocument;",
        )).values)

    private fun Instruction.shape() = listOf(opcode, namedRegisters(), controlRef())

    @Test fun `live delivery forwards the controller mode wide dialog and messages unchanged`() {
        for (build in Fixtures.declaredBuilds()) {
            val context = context(build)
            val deliveries = context.tgMutableClassDefBy(MESSAGES_CONTROLLER).methods
            val delivery = deliveries.single {
                !AccessFlags.STATIC.isSet(it.accessFlags) && it.returnType == "Z" &&
                    it.parameterTypes.map(CharSequence::toString) == listOf("I", "J", "Ljava/util/ArrayList;")
            }
            val registers = delivery.implementation!!.registerCount
            val stock = delivery.controlBody().filter { it.opcode != Opcode.NOP }.map { it.shape() }

            watchedChannelMediaPatch.execute(context)

            val hooked = delivery.controlBody().filter { it.opcode != Opcode.NOP }
            val entry = hooked.first()
            assertEquals(build.name, Opcode.INVOKE_STATIC_RANGE, entry.opcode)
            assertEquals(build.name, "$runtime->onMessages(${objectType}IJ$objectType)V", entry.controlRef())
            assertEquals("receiver, mode, both dialog words, messages", (registers - 5 until registers).toList(), entry.namedRegisters())
            assertEquals("stock receives the same registers and executes normally", registers, delivery.implementation!!.registerCount)
            assertEquals(build.name, stock, hooked.drop(1).map { it.shape() })
        }
    }

    @Test fun `watch and read receipts share the header without consuming Telegram clicks`() {
        for (build in Fixtures.declaredBuilds()) {
            val context = context(build)
            val reads = context.resolveReadsMenu("Disable analytics")
            val header = reads.header
            val stock = header.delegate.controlBody().filter { it.opcode != Opcode.NOP }.map { it.shape() }
            context.installReadsMenu(reads)

            watchedChannelMediaPatch.execute(context)

            val shown = header.visibility.controlBody()
            assertEquals(build.name, listOf("$runtime->$menuSignature", "$READS_MENU->$menuSignature"), shown.take(2).map { it.controlRef() })
            assertEquals(listOf(header.visibility.implementation!!.registerCount - 1), shown.first().namedRegisters())
            val clicks = header.delegate.controlBody().filter { it.opcode != Opcode.NOP }
            assertEquals(build.name, "$runtime->$clickSignature", clicks[0].controlRef())
            assertEquals(build.name, "$READS_MENU->$clickSignature", clicks[4].controlRef())
            val first = header.delegate.implementation!!.registerCount - 2
            assertEquals(listOf(first, first + 1), clicks[0].namedRegisters())
            assertEquals(stock, clicks.drop(8).map { it.shape() })
            val flow = ControlFlow.of(header.delegate)
            assertEquals(Opcode.IF_EQZ, clicks[2].opcode)
            assertEquals("false from watch asks read receipts", setOf(3, 4), flow.normal[2].toSet())
            assertEquals(Opcode.RETURN_VOID, clicks[3].opcode)
            assertEquals(Opcode.IF_EQZ, clicks[6].opcode)
            assertEquals("false from read receipts runs Telegram", setOf(7, 8), flow.normal[6].toSet())
            assertEquals(Opcode.RETURN_VOID, clicks[7].opcode)

            val setLabel = context.tgMutableClassDefBy(runtime).methods.single { it.origName == "setHeaderText" }
            assertEquals("a changed watch state updates Telegram's existing item", header.setHeaderText.toString(),
                setLabel.controlBody().single { it.opcode == Opcode.INVOKE_VIRTUAL }.call().toString())
        }
    }
}
