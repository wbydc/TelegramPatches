/*
 * Copyright 2026 HushTelegram contributors
 * https://github.com/SysAdminDoc/HushTelegram
 */
package app.morphe.patches.telegram.misc.folders

import app.morphe.util.names.replaceInstruction
import app.morphe.util.names.addInstruction
import app.morphe.patcher.patch.BytecodePatchContext
import app.morphe.patcher.util.proxy.mutableTypes.MutableMethod
import app.morphe.patches.telegram.misc.chattypefolders.CLIENT_ACTIVATED
import app.morphe.patches.telegram.misc.chattypefolders.CLIENT_USER_ID
import app.morphe.patches.telegram.misc.chattypefolders.USER_CONFIG
import app.morphe.patches.telegram.misc.extension.EXTENSION_PACKAGE
import app.morphe.patches.telegram.misc.extension.requireStatusMethod
import app.morphe.patches.telegram.misc.extension.writeStub
import app.morphe.patches.telegram.misc.localcontrols.Mention
import app.morphe.patches.telegram.misc.localcontrols.controlBody
import app.morphe.patches.telegram.misc.localcontrols.controlHook
import app.morphe.patches.telegram.misc.localcontrols.controlRef
import app.morphe.patches.telegram.misc.localcontrols.forEachClassMentioning
import app.morphe.patches.telegram.misc.notifications.NOTIFICATIONS
import app.morphe.util.names.origString
import app.morphe.util.names.tgMutableClassDefByOrNull
import app.morphe.util.namedRegisters
import com.android.tools.smali.dexlib2.AccessFlags
import com.android.tools.smali.dexlib2.Opcode
import com.android.tools.smali.dexlib2.iface.Method
import com.android.tools.smali.dexlib2.iface.instruction.Instruction
import com.android.tools.smali.dexlib2.iface.instruction.OneRegisterInstruction
import app.morphe.util.names.origType
import app.morphe.util.names.tgMutableClassDefBy

internal const val HIDDEN_ACCOUNTS = "$EXTENSION_PACKAGE/misc/HiddenAccounts;"
private const val ADD_ACCOUNT_LABEL = "Lorg/telegram/messenger/R\$string;->AddAccount:I"
private const val ACCOUNTS_HOOK = "$HIDDEN_ACCOUNTS->activated(Ljava/lang/Object;)Z"
internal const val NOTIFIES_HOOK = "$HIDDEN_ACCOUNTS->notifies(Ljava/lang/Object;)Z"
internal const val SHOW_NOTIFICATION = "$NOTIFICATIONS->showOrUpdateNotification(Z)V"
internal const val SWITCHER_OPENED = "$HIDDEN_ACCOUNTS->switcherOpened(Ljava/lang/Object;Landroid/view/View;)V"
internal const val SWITCHER_ROW = "$HIDDEN_ACCOUNTS->switcherRow(Landroid/view/View;ILjava/lang/Object;)V"
private const val SET_ON_CLICK = "Landroid/view/View;->setOnClickListener(Landroid/view/View\$OnClickListener;)V"
private const val INT_VALUE = "Ljava/lang/Integer;->intValue()I"

/**
 * The account lists Telegram builds (the switcher on the main screen and the one in Settings):
 * each is a method that adds the Add account row and asks every account slot whether it is
 * signed in. [calls] are those questions, to be put to the extension instead.
 */
internal class HiddenAccountsPlan(
    val calls: List<Pair<MutableMethod, List<Int>>>,
    /** The account switchers (the Profile tab's and the Settings screen's), which get long press and swipe up on their rows. */
    val switchers: List<MutableMethod> = emptyList(),
    val switcherGap: String? = null,
    /** Where an account's notification asks whether the account is signed in, or null with [muteGap] saying why. */
    val mute: MutableMethod? = null,
    val muteGap: String? = null,
)

/**
 * Where the switcher's rows are made: [row] is a row's register once its tap action is set at
 * [click], [slot] holds its account slot and [options] the menu it goes in.
 */
internal class SwitcherSpots(val click: Int, val row: Int, val slot: Int, val options: Int)

/** What [resolveHiddenAccounts] found: the plan, or why this build's account lists can't hide an account. */
internal class HiddenAccountsResult(val plan: HiddenAccountsPlan?, val missing: String?)

/**
 * Finds the account lists and checks the stubs can be given Telegram's code, or reports why not.
 * Nothing is changed until [applyHiddenAccounts], so a refusal leaves the app untouched.
 */
internal fun BytecodePatchContext.resolveHiddenAccounts(): HiddenAccountsResult {
    fun refuse(why: String) = HiddenAccountsResult(null, why)
    try {
        requireStatusMethod("hiddenAccounts")
        requireStatusMethod("hiddenMute")
        controlHook(HIDDEN_ACCOUNTS, "activated", listOf("Ljava/lang/Object;"), "Z")
        controlHook(HIDDEN_ACCOUNTS, "isActive", listOf("Ljava/lang/Object;"), "Z")
        controlHook(HIDDEN_ACCOUNTS, "userIdOf", listOf("Ljava/lang/Object;"), "J")
        controlHook(HIDDEN_ACCOUNTS, "switcherOpened", listOf("Ljava/lang/Object;", "Landroid/view/View;"), "V")
        controlHook(HIDDEN_ACCOUNTS, "switcherRow", listOf("Landroid/view/View;", "I", "Ljava/lang/Object;"), "V")
        controlHook(HIDDEN_ACCOUNTS, "reopenSwitcher", listOf("Ljava/lang/Object;", "Landroid/view/View;"), "V")
        controlHook(HIDDEN_ACCOUNTS, "notifies", listOf("Ljava/lang/Object;"), "Z")
    } catch (failed: Exception) {
        return refuse("the account hider's hooks are missing (${failed.javaClass.simpleName}: ${failed.message})")
    }
    val lists = mutableListOf<Pair<String, String>>()
    forEachClassMentioning(Mention.reference(CLIENT_ACTIVATED)) { cls ->
        if (cls.origType.startsWith("Lapp/hushtelegram/")) return@forEachClassMentioning
        // A list with the Add account row, or one that collects the signed-in slots without it (the
        // Settings screen's list and switcher, and the account picker for website logins).
        cls.methods.filter { m -> m.listCalls().isNotEmpty() }.forEach { lists += cls.type to "${it.name}(${it.parameterTypes.joinToString("")})${it.returnType}" }
    }
    if (lists.isEmpty()) return refuse("Telegram's account lists are missing")
    val calls = mutableListOf<Pair<MutableMethod, List<Int>>>()
    for ((type, signature) in lists) {
        val method = tgMutableClassDefBy(type).methods.single { "${it.name}(${it.parameterTypes.joinToString("")})${it.returnType}" == signature }
        val body = method.controlBody()
        val at = method.listCalls()
        // A plain one-register call, so it can be swapped for a static call on the same register.
        if (!at.all { body[it].opcode == Opcode.INVOKE_VIRTUAL && body[it].namedRegisters().size == 1 }) {
            return refuse("an account list no longer asks with a plain call ($type)")
        }
        calls += method to at
    }
    // A switcher is a popup a long press opens: an instance method given the pressed view.
    val shaped = calls.map { it.first }.filter { it.isSwitcherShaped() }
    val switchers = shaped.filter { switcherSpots(it) != null }
    val gap = when {
        shaped.isEmpty() -> "the account switcher is missing"
        switchers.size != shaped.size -> "an account switcher no longer builds its rows the way the gestures expect"
        else -> null
    }
    val notifier = tgMutableClassDefByOrNull(NOTIFICATIONS)?.methods?.singleOrNull { it.origString() == SHOW_NOTIFICATION }
    val mute = notifier?.takeIf { muteSpot(it) != null }
    val muteGap = when {
        notifier == null -> "the notification builder is missing"
        mute == null -> "the notification builder no longer starts by asking whether the account is signed in"
        else -> null
    }
    return HiddenAccountsResult(HiddenAccountsPlan(calls, switchers, gap, mute, muteGap), null)
}

/**
 * NotificationsController.showOrUpdateNotification opens by asking whether its account is signed
 * in, and on a no clears the account's notification and returns. That first question, a plain call.
 */
internal fun muteSpot(method: MutableMethod): Int? {
    val body = method.controlBody()
    val at = body.indices.firstOrNull { body[it].controlRef() == CLIENT_ACTIVATED } ?: return null
    return at.takeIf { it < 12 && body[it].opcode == Opcode.INVOKE_VIRTUAL && body[it].namedRegisters().size == 1 }
}

/**
 * Finds the one place the switcher adds a row to its menu, the row's tap action just before, and the
 * slot the row is for, still in its register there. Null when any of it doesn't hold.
 */
private const val INTEGER_VALUE_OF = "Ljava/lang/Integer;->valueOf(I)Ljava/lang/Integer;"

/**
 * The signed-in questions an account list asks: every one in a method with the Add account row, or
 * else each one whose yes puts the slot in a list (`list.add(Integer.valueOf(slot))` right after).
 */
internal fun Method.listCalls(): List<Int> {
    val body = controlBody()
    val asks = body.indices.filter { body[it].controlRef() == CLIENT_ACTIVATED }
    if (asks.isEmpty() || body.any { it.controlRef() == ADD_ACCOUNT_LABEL }) return asks
    return asks.filter { at ->
        (at + 1 until minOf(body.size - 2, at + 9)).any { j ->
            body[j].controlRef() == INTEGER_VALUE_OF && body[j + 2].controlRef() == "Ljava/util/ArrayList;->add(Ljava/lang/Object;)Z"
        }
    }
}

private fun Method.isSwitcherShaped() = !AccessFlags.STATIC.isSet(accessFlags) && AccessFlags.PUBLIC.isSet(accessFlags) &&
    parameterTypes.map { it.toString() } == listOf("Landroid/view/View;") && returnType == "V"

internal fun switcherSpots(method: Method): SwitcherSpots? {
    val body = method.controlBody()
    val adds = body.indices.filter { i ->
        body[i].opcode == Opcode.INVOKE_VIRTUAL && body[i].controlRef()?.endsWith("(Landroid/view/View;Landroid/widget/LinearLayout\$LayoutParams;)V") == true &&
            !body[i].controlRef()!!.startsWith("Landroid/")
    }
    val add = adds.singleOrNull() ?: return null
    val (options, row) = body[add].namedRegisters().let { if (it.size == 3) it[0] to it[1] else return null }
    val click = (add - 1 downTo 0).firstOrNull { body[it].controlRef() == SET_ON_CLICK && body[it].namedRegisters().first() == row } ?: return null
    val read = body.indices.filter { body[it].controlRef() == INT_VALUE }.singleOrNull() ?: return null
    val result = body.getOrNull(read + 1) as? OneRegisterInstruction ?: return null
    if (body[read + 1].opcode != Opcode.MOVE_RESULT || read + 1 >= click) return null
    val slot = result.registerA
    fun Instruction.writes(register: Int) = opcode.setsRegister() && (this as? OneRegisterInstruction)?.registerA.let {
        it == register || (opcode.setsWideRegister() && it == register - 1)
    }
    // The slot, the row and the menu must still be what they were where the extension is told about them.
    if ((read + 2..click).any { body[it].writes(slot) }) return null
    if (maxOf(row, slot, options) > 15) return null
    return SwitcherSpots(click, row, slot, options)
}

/** The stubs' bodies: the signed-in question as Telegram answers it, and who the account is. */
internal fun BytecodePatchContext.writeHiddenAccountsStubs(plan: HiddenAccountsPlan? = null) {
    plan?.switchers?.takeIf { it.isNotEmpty() }?.let { switchers ->
        // One branch per switcher's screen, picked by the screen the switcher was opened from.
        val branches = switchers.mapIndexed { i, switcher -> """
            instance-of v0, p0, ${switcher.definingClass}
            if-eqz v0, :hush_next_$i
            check-cast p0, ${switcher.definingClass}
            invoke-virtual {p0, p1}, ${switcher.definingClass}->${switcher.name}(Landroid/view/View;)V
            return-void
            :hush_next_$i
        """ }.joinToString("")
        writeStub(HIDDEN_ACCOUNTS, "reopenSwitcher", 3, branches + "\nreturn-void\n")
    }
    writeStub(HIDDEN_ACCOUNTS, "isActive", 2, """
        check-cast p0, $USER_CONFIG
        invoke-virtual {p0}, $CLIENT_ACTIVATED
        move-result v0
        return v0
    """)
    writeStub(HIDDEN_ACCOUNTS, "userIdOf", 3, """
        check-cast p0, $USER_CONFIG
        invoke-virtual {p0}, $CLIENT_USER_ID
        move-result-wide v0
        return-wide v0
    """)
}

/** Puts each account list's signed-in questions to the extension, on the same register. */
internal fun applyHiddenAccounts(plan: HiddenAccountsPlan) {
    for ((method, at) in plan.calls) {
        for (index in at) {
            val register = method.controlBody()[index].namedRegisters().single()
            method.replaceInstruction(index, "invoke-static {v$register}, $ACCOUNTS_HOOK")
        }
    }
    plan.mute?.let { method ->
        muteSpot(method)?.let { index ->
            val register = method.controlBody()[index].namedRegisters().single()
            method.replaceInstruction(index, "invoke-static {v$register}, $NOTIFIES_HOOK")
        }
    }
    for (switcher in plan.switchers) {
        val spots = switcherSpots(switcher) ?: continue
        val registers = switcher.implementation!!.registerCount
        val host = registers - 2
        // The later index first, so the opening call doesn't move it.
        switcher.addInstruction(spots.click + 1, "invoke-static {v${spots.row}, v${spots.slot}, v${spots.options}}, $SWITCHER_ROW")
        switcher.addInstruction(0, "invoke-static/range {v$host .. v${host + 1}}, $SWITCHER_OPENED")
    }
}
