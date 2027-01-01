/*
 * Copyright 2026 HushTelegram contributors
 * https://github.com/SysAdminDoc/HushTelegram
 */
package app.morphe.patches.telegram.misc.folders

import app.morphe.ExtensionDex
import app.morphe.Fixtures
import app.morphe.FixtureDex
import app.morphe.PatchContexts
import app.morphe.patches.telegram.misc.chattypefolders.CLIENT_ACTIVATED
import app.morphe.patches.telegram.misc.chattypefolders.CLIENT_USER_ID
import app.morphe.patches.telegram.misc.chattypefolders.USER_CONFIG
import com.android.tools.smali.dexlib2.Opcode
import com.android.tools.smali.dexlib2.iface.instruction.ReferenceInstruction
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import app.morphe.util.namedRegisters
import app.morphe.util.names.origDefiningClass
import app.morphe.patches.telegram.misc.notifications.NOTIFICATIONS
import app.morphe.util.names.origRef
import app.morphe.util.names.origName
import app.morphe.util.names.tgMutableClassDefBy

private const val ADD_ACCOUNT = "Lorg/telegram/messenger/R\$string;->AddAccount:I"

/**
 * The classes with an account list: a method that asks who is signed in and adds the Add account
 * row, or is given a pressed view to open a switcher from.
 */
internal fun accountListHosts(build: File) = FixtureDex.classesWhere(build, { true }) { m ->
    val refs = m.implementation?.instructions?.mapNotNull { it.origRef() }.orEmpty()
    CLIENT_ACTIVATED in refs && (ADD_ACCOUNT in refs || "Ljava/lang/Integer;->valueOf(I)Ljava/lang/Integer;" in refs)
}

/** Both pinned builds' account lists, which the account hider swaps the signed-in question in. */
class HiddenAccountsFixtureTest {
    private fun hosts(build: File) = (ExtensionDex.classes() + launchFolderHosts(build) + accountListHosts(build)).distinctBy { it.type }

    @Test fun `every account list asks the extension instead of the signed in check`() {
        for (build in Fixtures.declaredBuilds()) {
            val name = build.name
            val context = PatchContexts.of(hosts(build))
            val result = context.resolveHiddenAccounts()
            assertNull("$name: ${result.missing}", result.missing)
            val plan = result.plan!!
            // The Profile tab's switcher, the Settings screen's switcher and list, the profile's list,
            // the account picker for website logins and the one on 13.5's screen for an account that
            // has to confirm its number.
            assertEquals("$name: every account list", 6, plan.calls.size)
            val before = plan.calls.map { (method, at) -> at.size to method.implementation!!.instructions.count { it.opcode != Opcode.NOP } }
            context.writeHiddenAccountsStubs(plan)
            applyHiddenAccounts(plan)
            plan.calls.forEachIndexed { i, (method, at) ->
                val body = method.implementation!!.instructions.filter { it.opcode != Opcode.NOP }
                val added = if (plan.switchers.any { it === method }) 2 else 0
                assertEquals("$name: same length", before[i].second + added, body.size)
                val refs = body.map { it.origRef() }
                assertEquals("$name: no stock question left", 0, refs.count { it == CLIENT_ACTIVATED })
                assertEquals("$name: each question handed over", at.size, refs.count { it == "$HIDDEN_ACCOUNTS->activated(Ljava/lang/Object;)Z" })
                body.filter { it.origRef()?.startsWith(HIDDEN_ACCOUNTS) == true }
                    .forEach { assertTrue("$name: a static call", it.opcode == Opcode.INVOKE_STATIC || it.opcode == Opcode.INVOKE_STATIC_RANGE) }
            }
        }
    }

    @Test fun `the switcher tells the extension it opened and hands over each row with its slot and menu`() {
        for (build in Fixtures.declaredBuilds()) {
            val name = build.name
            val context = PatchContexts.of(hosts(build))
            val plan = context.resolveHiddenAccounts().plan!!
            assertNull("$name: ${plan.switcherGap}", plan.switcherGap)
            assertEquals("$name: the Profile tab's switcher and the Settings screen's", 2, plan.switchers.size)
            val stocks = plan.switchers.map { it.implementation!!.instructions.toList() }
            context.writeHiddenAccountsStubs(plan)
            applyHiddenAccounts(plan)
            for ((n, switcher) in plan.switchers.withIndex()) {
            val stock = stocks[n]
            // Found again on the patched body, where the opening call sits first.
            val spots = switcherSpots(switcher)!!.let { SwitcherSpots(it.click - 1, it.row, it.slot, it.options) }
            val body = switcher.implementation!!.instructions.toList()
            assertEquals("$name: opened first", SWITCHER_OPENED, body[0].origRef())
            assertEquals(Opcode.INVOKE_STATIC_RANGE, body[0].opcode)
            val count = switcher.implementation!!.registerCount
            assertEquals("$name: this and the anchor", count - 2,
                (body[0] as com.android.tools.smali.dexlib2.iface.instruction.RegisterRangeInstruction).startRegister)
            // Stock index click sits one later after the opening call, and the row call right after it.
            assertEquals("$name: the row's tap action", stock[spots.click].opcode, body[spots.click + 1].opcode)
            val row = body[spots.click + 2]
            assertEquals("$name: then the row", SWITCHER_ROW, row.origRef())
            assertEquals(listOf(spots.row, spots.slot, spots.options), row.namedRegisters())
            // The signed-in questions became static calls on the same register; everything else is stock.
            assertEquals("$name: nothing else moved", stock.map { if (it.origRef() == CLIENT_ACTIVATED) Opcode.INVOKE_STATIC else it.opcode },
                body.filterIndexed { i, _ -> i != 0 && i != spots.click + 2 }.map { it.opcode })
            val reopen = context.tgMutableClassDefBy(HIDDEN_ACCOUNTS).methods.single { it.origName == "reopenSwitcher" }
                .implementation!!.instructions.map { it.origRef() }
            assertTrue("$name: reopen can call ${switcher.definingClass}",
                "${switcher.definingClass}->${switcher.name}(Landroid/view/View;)V" in reopen)
            }
        }
    }

    @Test fun `the notification builder asks the extension whether a hidden account may notify`() {
        for (build in Fixtures.declaredBuilds()) {
            val name = build.name
            val notifications = FixtureDex.classesWhere(build, { true }) { it.origDefiningClass == NOTIFICATIONS }
                .map(com.android.tools.smali.dexlib2.immutable.ImmutableClassDef::of)
            val context = PatchContexts.of((hosts(build) + notifications).distinctBy { it.type })
            val plan = context.resolveHiddenAccounts().plan!!
            assertNull("$name: ${plan.muteGap}", plan.muteGap)
            val method = plan.mute!!
            val at = muteSpot(method)!!
            val stock = method.implementation!!.instructions.toList()
            applyHiddenAccounts(plan)
            val body = method.implementation!!.instructions.toList()
            assertEquals("$name: same length", stock.size, body.size)
            assertEquals(NOTIFIES_HOOK, body[at].origRef())
            assertEquals(Opcode.INVOKE_STATIC, body[at].opcode)
            assertEquals("$name: on the config's register", stock[at].namedRegisters(), body[at].namedRegisters())
            assertEquals("$name: a no still clears and returns", Opcode.MOVE_RESULT, body[at + 1].opcode)
        }
    }

    @Test fun `the stubs ask the config whether it is signed in and for its user`() {
        for (build in Fixtures.declaredBuilds()) {
            val context = PatchContexts.of(hosts(build))
            context.writeHiddenAccountsStubs()
            val classDef = context.tgMutableClassDefBy(HIDDEN_ACCOUNTS)
            fun refs(method: String): List<String?> = classDef.methods.single { it.origName == method }.implementation!!.instructions
                .filter { it.opcode != Opcode.NOP }.map { it.origRef() }
            assertEquals("${build.name} isActive", listOf(USER_CONFIG, CLIENT_ACTIVATED, null, null), refs("isActive"))
            assertEquals("${build.name} userIdOf", listOf(USER_CONFIG, CLIENT_USER_ID, null, null), refs("userIdOf"))
        }
    }

    @Test fun `a build without an account list is refused and left alone`() {
        for (build in Fixtures.declaredBuilds()) {
            val lists = accountListHosts(build).map { it.type }.toSet()
            val context = PatchContexts.of((ExtensionDex.classes() + launchFolderHosts(build).filter { it.type !in lists }).distinctBy { it.type })
            val result = context.resolveHiddenAccounts()
            assertNull(result.plan)
            assertTrue("${build.name}: ${result.missing}", result.missing.orEmpty().contains("account lists are missing"))
        }
    }
}
