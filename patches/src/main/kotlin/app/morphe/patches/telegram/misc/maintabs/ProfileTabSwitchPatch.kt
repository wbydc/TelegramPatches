/*
 * Copyright 2026 HushTelegram contributors
 * https://github.com/SysAdminDoc/HushTelegram
 */
package app.morphe.patches.telegram.misc.maintabs

import app.morphe.patcher.extensions.InstructionExtensions.getInstruction
import app.morphe.patcher.patch.BytecodePatchContext
import app.morphe.patcher.patch.PatchException
import app.morphe.patcher.patch.bytecodePatch
import app.morphe.patcher.util.proxy.mutableTypes.MutableMethod
import app.morphe.patcher.util.smali.ExternalLabel
import app.morphe.patches.shared.compat.AppCompatibilities
import app.morphe.patches.telegram.misc.extension.EXTENSION_PACKAGE
import app.morphe.patches.telegram.misc.extension.enableStatus
import app.morphe.patches.telegram.misc.extension.freeLocalsAt
import app.morphe.patches.telegram.misc.extension.localRegisterCount
import app.morphe.patches.telegram.misc.extension.parameterRegisterNumber
import app.morphe.patches.telegram.misc.extension.requireStatusMethod
import app.morphe.patches.telegram.misc.extension.requireThisIntact
import app.morphe.patches.telegram.misc.extension.telegramExtensionPatch
import app.morphe.patches.telegram.misc.extension.writeStub
import app.morphe.patches.telegram.misc.localcontrols.controlBody
import app.morphe.patches.telegram.misc.localcontrols.controlField
import app.morphe.patches.telegram.misc.localcontrols.controlHook
import app.morphe.patches.telegram.misc.localcontrols.controlRef
import app.morphe.patches.telegram.misc.localcontrols.requireReachable
import app.morphe.patches.telegram.misc.settings.settingsPatch
import app.morphe.util.ControlFlow
import app.morphe.util.addInstructionsAtControlFlowLabel
import app.morphe.util.call
import app.morphe.util.definitionReaches
import app.morphe.util.namedRegisters
import app.morphe.util.names.origParameterTypes
import app.morphe.util.names.origReturnType
import app.morphe.util.names.tgMutableClassDefBy
import app.morphe.util.names.tgMutableClassDefByOrNull
import com.android.tools.smali.dexlib2.AccessFlags
import com.android.tools.smali.dexlib2.Opcode
import com.android.tools.smali.dexlib2.immutable.ImmutableMethod

private const val PATCH = "Double tap to switch accounts"
internal const val PROFILE_TAB_SWITCH = "$EXTENSION_PACKAGE/misc/ProfileTabSwitch;"
internal const val TAB_TAPPED = "$PROFILE_TAB_SWITCH->tabTapped(Ljava/lang/Object;Landroid/view/View;I)Z"
internal const val SCREEN_BUILT = "$PROFILE_TAB_SWITCH->screenBuilt(Ljava/lang/Object;)V"
internal const val LAUNCH_ACTIVITY = "Lorg/telegram/ui/LaunchActivity;"
private const val SET_ON_CLICK = "Landroid/view/View;->setOnClickListener(Landroid/view/View\$OnClickListener;)V"
private const val OBJECT = "Ljava/lang/Object;"
private const val VIEW = "Landroid/view/View;"
private val OBJECT_MOVES = setOf(Opcode.MOVE_OBJECT, Opcode.MOVE_OBJECT_FROM16, Opcode.MOVE_OBJECT_16)

@Suppress("unused")
val profileTabSwitchPatch = bytecodePatch(
    name = PATCH,
    description = "A double tap on the Profile tab at the bottom of the main screen switches to your next signed-in account and " +
        "comes back to the tab you were on. With Hide accounts on, the accounts it hides are skipped. A single tap works as " +
        "before. Starts off. Turn it on in wbydc patches settings > Chat list.",
    default = true,
) {
    category("Chats")
    dependsOn(settingsPatch, telegramExtensionPatch)
    compatibleWith(*AppCompatibilities.telegram())
    execute {
        val site = resolveProfileTabSwitch()
        // Assembled on copies first, so a refusal leaves the app untouched.
        site.insert { MutableMethod(ImmutableMethod.of(it)) }
        writeProfileTabStubs(site)
        site.insert { it }
        enableStatus("profileTabSwitch")
    }
}

/**
 * Where the gesture goes in. [tap] is the bar's click listener, whose case for the main screen's
 * tabs starts at [castAt] by casting the screen into [screen]; [view] holds the tapped tab there,
 * [position] the tab's page and [answer] is free. [build] is the main screen's createView, which
 * returns at [buildReturn]. [instance] and [switchTo] are LaunchActivity's own field and account
 * switch, as the account switcher's rows call them.
 */
internal class ProfileTabSite(
    val plan: MainTabsPlan,
    val tap: MutableMethod,
    val castAt: Int,
    val screen: Int,
    val view: Int,
    val position: Int,
    val answer: Int,
    val build: MutableMethod,
    val buildReturn: Int,
    val instance: String,
    val switchTo: String,
) {
    /** Puts both hooks into the method [pick] returns for each, the real one or a copy. */
    fun insert(pick: (MutableMethod) -> MutableMethod) {
        val tapTarget = pick(tap)
        tapTarget.addInstructionsAtControlFlowLabel(castAt, """
            invoke-static {v$screen, v$view, v$position}, $TAB_TAPPED
            move-result v$answer
            if-eqz v$answer, :hush_stock
            return-void
        """, ExternalLabel("hush_stock", tapTarget.getInstruction(castAt)))
        val self = build.localRegisterCount()
        pick(build).addInstructionsAtControlFlowLabel(buildReturn, "invoke-static/range {v$self .. v$self}, $SCREEN_BUILT")
    }
}

/**
 * The main screen hands each tab of its bar a click listener with the tab's page. Its case for the
 * main screen casts the screen, and when the tab isn't the page showing marks the tab and turns
 * the pager to it; the hook goes in front of that cast, before anything moves. The Profile tab is
 * the last of the screen's tabs, the one it makes itself rather than by label. A switcher row's
 * account switch is the screen's static method that reads LaunchActivity's instance and calls its
 * one-int method with the row's slot.
 */
internal fun BytecodePatchContext.resolveProfileTabSwitch(): ProfileTabSite {
    requireStatusMethod("profileTabSwitch")
    controlHook(PROFILE_TAB_SWITCH, "tabTapped", listOf(OBJECT, VIEW, "I"), "Z")
    controlHook(PROFILE_TAB_SWITCH, "screenBuilt", listOf(OBJECT), "V")
    controlHook(PROFILE_TAB_SWITCH, "page", listOf(OBJECT), "I")
    controlHook(PROFILE_TAB_SWITCH, "profileTab", listOf(OBJECT), OBJECT)
    controlHook(PROFILE_TAB_SWITCH, "switchTo", listOf("I"), "Z")
    controlHook(PROFILE_TAB_SWITCH, "select", listOf(OBJECT, "I"), "V")
    val plan = resolveMainTabs()
    val screenClass = tgMutableClassDefBy(plan.screen)
    val build = screenClass.methods.single(::isBuild)
    val body = build.controlBody()
    val flow = ControlFlow.of(build)

    // The Profile tab: the one tab view the screen makes itself, stored last in the kept tabs.
    val tabType = plan.tabs.substringAfter(":[")
    val made = body.indices.filter { body[it].opcode == Opcode.NEW_INSTANCE && body[it].controlRef() == tabType }
    shape(made.size == 1, "the main screen no longer makes one of its tabs itself (${made.size})")
    val arrays = body.indices.filter { body[it].opcode == Opcode.NEW_ARRAY && body[it].controlRef() == "[$tabType" }
    shape(arrays.size == 1, "the main screen no longer makes one array of tabs")
    val size = constant(body, flow, arrays.single(), body[arrays.single()].namedRegisters()[1])
    val profileStored = body.indices.any { at ->
        body[at].opcode == Opcode.APUT_OBJECT && body[at].namedRegisters().let { (value, _, index) ->
            size != null && constant(body, flow, at, index) == size - 1 && defined(flow, at, value) == made.single()
        }
    }
    shape(profileStored, "the tab the main screen makes itself is no longer its last tab")

    // The build's one return, where the new screen is told about.
    val returns = body.indices.filter { body[it].opcode == Opcode.RETURN_OBJECT }
    shape(returns.size == 1, "the main screen's build no longer returns one way (${returns.size})")
    build.requireThisIntact(PATCH, returns)

    // The tap: the listener the build hands the tabs, at its case for this screen.
    val listeners = body.indices.filter { body[it].opcode == Opcode.INVOKE_VIRTUAL && body[it].controlRef() == SET_ON_CLICK }
        .mapNotNull { at -> defined(flow, at, body[at].namedRegisters()[1])?.takeIf { body[it].opcode == Opcode.NEW_INSTANCE } }
        .mapNotNull { body[it].controlRef() }.distinct()
    val slideName = plan.slide.substringAfter("->").substringBefore("(")
    val cases = listeners.mapNotNull { tgMutableClassDefByOrNull(it) }.flatMap { listener ->
        listener.methods.filter { m ->
            m.name == "onClick" && !AccessFlags.STATIC.isSet(m.accessFlags) && m.origParameterTypes == listOf(VIEW) && m.origReturnType == "V"
        }.flatMap { m ->
            val code = m.controlBody()
            code.indices.filter { code[it].opcode == Opcode.CHECK_CAST && code[it].controlRef() == plan.screen }.mapNotNull { cast ->
                val end = (cast until code.size).firstOrNull { code[it].opcode == Opcode.RETURN_VOID } ?: return@mapNotNull null
                val mark = (cast until end).singleOrNull { code[it].opcode == Opcode.INVOKE_VIRTUAL && code[it].controlRef() == plan.mark }
                val slide = (cast until end).singleOrNull { at ->
                    code[at].opcode == Opcode.INVOKE_VIRTUAL && code[at].call()?.let {
                        it.name == slideName && it.parameterTypes.map(CharSequence::toString) == listOf("I") && it.returnType == "Z"
                    } == true
                }
                if (mark == null || slide == null || mark > slide) null else Triple(m, cast, mark)
            }
        }
    }
    shape(cases.size == 1, "the main screen's tab tap is missing or ambiguous (${cases.size})")
    val (tap, castAt, markAt) = cases.single()
    val code = tap.controlBody()
    val tapFlow = ControlFlow.of(tap)
    val screen = code[castAt].namedRegisters()[0]
    val position = code[markAt].namedRegisters()[1]
    // A switch's cases share the method, so what a register holds is read from the writes that reach, not the nearest one.
    fun reaching(use: Int, register: Int) = code.indices.filter { at ->
        code[at].opcode.setsRegister() && code[at].namedRegisters().firstOrNull() == register && tapFlow.definitionReaches(at, use, register)
    }
    shape(code[markAt].namedRegisters()[0] == screen && reaching(markAt, screen) == listOf(castAt),
        "the tab tap marks its tab on something other than the screen it cast")
    val positionSet = reaching(castAt, position)
    shape(positionSet.size == 1 && reaching(markAt, position) == positionSet, "the tab tap's page changes before it marks the tab")
    // The tapped tab: the listener's own parameter, or the one copy of it that reaches the cast.
    val parameter = tap.parameterRegisterNumber(0)
    val view = if (parameter <= 15 && code.none { it.opcode.setsRegister() && it.namedRegisters().firstOrNull() == parameter }) parameter
    else code.indices.firstOrNull { at ->
        code[at].opcode in OBJECT_MOVES && code[at].namedRegisters().let { it[1] == parameter && it[0] <= 15 } &&
            tapFlow.definitionReaches(at, castAt, code[at].namedRegisters()[0])
    }?.let { code[it].namedRegisters()[0] }
    shape(view != null, "the tapped tab is out of the hook's reach in the tab tap")
    shape(screen <= 15 && position <= 15, "the tab tap's registers are out of a call's reach")
    val answer = tap.freeLocalsAt(PATCH, castAt, 1, highest = 255).single()

    // The account switch, as a switcher row makes it.
    val switches = screenClass.methods.filter { m ->
        AccessFlags.STATIC.isSet(m.accessFlags) && m.parameterTypes.size == 3 && m.parameterTypes[0] == plan.screen &&
            m.parameterTypes[1] == "I" && m.returnType == "V"
    }.mapNotNull { m ->
        val steps = m.controlBody()
        val slot = m.parameterRegisterNumber(1)
        val compares = steps.any { it.opcode == Opcode.IGET && it.controlField()?.name == "currentAccount" }
        val instance = steps.singleOrNull { it.opcode == Opcode.SGET_OBJECT && it.controlField()?.type == LAUNCH_ACTIVITY }
        val call = steps.singleOrNull { insn ->
            insn.opcode == Opcode.INVOKE_VIRTUAL && insn.call()?.let {
                it.definingClass == LAUNCH_ACTIVITY && it.parameterTypes.map(CharSequence::toString) == listOf("I") && it.returnType == "V"
            } == true && insn.namedRegisters()[1] == slot
        }
        if (compares && instance != null && call != null) instance.controlRef()!! to call.controlRef()!! else null
    }.distinct()
    shape(switches.size == 1, "the account switcher's switch is missing or ambiguous (${switches.size})")
    val (instance, switchTo) = switches.single()
    requireReachable(instance, static = true)
    requireReachable(switchTo, static = false)

    return ProfileTabSite(plan, tap, castAt, screen, view!!, position, answer, build, returns.single(), instance, switchTo)
}

/** The stubs' bodies: the page showing, the Profile tab, LaunchActivity's switch, and turning to a page. */
internal fun BytecodePatchContext.writeProfileTabStubs(site: ProfileTabSite) {
    val plan = site.plan
    writeStub(PROFILE_TAB_SWITCH, "page", 2, """
        check-cast p0, ${plan.screen}
        iget-object v0, p0, ${plan.pager}
        if-eqz v0, :hush_none
        iget v0, v0, ${plan.position}
        return v0
        :hush_none
        const/4 v0, -0x1
        return v0
    """)
    writeStub(PROFILE_TAB_SWITCH, "profileTab", 3, """
        check-cast p0, ${plan.screen}
        iget-object v0, p0, ${plan.tabs}
        if-eqz v0, :hush_none
        array-length v1, v0
        if-eqz v1, :hush_none
        add-int/lit8 v1, v1, -0x1
        aget-object v0, v0, v1
        return-object v0
        :hush_none
        const/4 v0, 0x0
        return-object v0
    """)
    writeStub(PROFILE_TAB_SWITCH, "switchTo", 2, """
        sget-object v0, ${site.instance}
        if-eqz v0, :hush_none
        invoke-virtual {v0, p0}, ${site.switchTo}
        const/4 v0, 0x1
        return v0
        :hush_none
        const/4 v0, 0x0
        return v0
    """)
    writeStub(PROFILE_TAB_SWITCH, "select", 4, """
        check-cast p0, ${plan.screen}
        iget-object v0, p0, ${plan.pager}
        if-eqz v0, :hush_done
        invoke-virtual {v0, p1}, ${plan.set}
        const/4 v1, 0x0
        invoke-virtual {p0, p1, v1}, ${plan.mark}
        :hush_done
        return-void
    """)
}

private fun shape(ok: Boolean, what: String) {
    if (!ok) throw PatchException("$PATCH: $what (before editing)")
}
