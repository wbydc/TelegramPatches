/*
 * Copyright 2026 HushTelegram contributors
 * https://github.com/SysAdminDoc/HushTelegram
 */
package app.morphe.patches.telegram.misc.channelpreview

import app.morphe.patches.telegram.misc.localcontrols.controlField
import com.android.tools.smali.dexlib2.iface.reference.FieldReference
import app.morphe.patcher.extensions.InstructionExtensions.getInstruction
import app.morphe.patcher.patch.BytecodePatchContext
import app.morphe.patcher.patch.PatchException
import app.morphe.patcher.patch.bytecodePatch
import app.morphe.patcher.util.proxy.mutableTypes.MutableMethod
import app.morphe.patcher.util.smali.ExternalLabel
import app.morphe.patches.shared.compat.AppCompatibilities
import app.morphe.patches.telegram.misc.extension.EXTENSION_PACKAGE
import app.morphe.patches.telegram.misc.extension.TL_METHOD
import app.morphe.patches.telegram.misc.extension.enableStatus
import app.morphe.patches.telegram.misc.extension.freeLocalsAt
import app.morphe.patches.telegram.misc.extension.localRegisterCount
import app.morphe.patches.telegram.misc.extension.requireStatusMethod
import app.morphe.patches.telegram.misc.extension.requireThisIntact
import app.morphe.patches.telegram.misc.extension.telegramExtensionPatch
import app.morphe.patches.telegram.misc.extension.writeStub
import app.morphe.patches.telegram.misc.localcontrols.Mention
import app.morphe.patches.telegram.misc.localcontrols.controlBody
import app.morphe.patches.telegram.misc.localcontrols.controlHook
import app.morphe.patches.telegram.misc.localcontrols.controlRef
import app.morphe.patches.telegram.misc.localcontrols.controlString
import app.morphe.patches.telegram.misc.localcontrols.forEachClassMentioning
import app.morphe.patches.telegram.misc.localcontrols.requireReachable
import app.morphe.patches.telegram.misc.settings.settingsPatch
import app.morphe.util.ControlFlow
import app.morphe.util.addInstructionsAtControlFlowLabel
import app.morphe.util.call
import app.morphe.util.definitionReaches
import app.morphe.util.namedRegisters
import app.morphe.util.names.origName
import app.morphe.util.names.origParameterTypes
import app.morphe.util.names.origReturnType
import app.morphe.util.names.origType
import app.morphe.util.names.tgMutableClassDefBy
import com.android.tools.smali.dexlib2.AccessFlags
import com.android.tools.smali.dexlib2.Opcode
import com.android.tools.smali.dexlib2.iface.Method
import com.android.tools.smali.dexlib2.immutable.ImmutableMethod

private const val PATCH = "Preview private channels"
internal const val CHANNEL_PREVIEW = "$EXTENSION_PACKAGE/misc/ChannelPreview;"
internal const val OFFER = "$CHANNEL_PREVIEW->offer(Ljava/lang/Object;Ljava/lang/String;I)Z"
internal const val CHAT_SHOWN = "$CHANNEL_PREVIEW->chatShown(Ljava/lang/Object;)V"
internal const val CHAT_CLOSED = "$CHANNEL_PREVIEW->chatClosed(Ljava/lang/Object;)V"
internal const val STARTED = "$CHANNEL_PREVIEW->started()V"
private const val INVITE_PEEK = "Lorg/telegram/tgnet/TLRPC\$TL_chatInvitePeek;"
private const val TL_OBJECT = "Lorg/telegram/tgnet/TLObject;"
private const val CONTEXT = "Landroid/content/Context;"
private const val STRING = "Ljava/lang/String;"
private const val OBJECT = "Ljava/lang/Object;"
private const val DIALOG = "Landroid/app/Dialog;"
private const val BUNDLE = "Landroid/os/Bundle;"
private const val VIEW = "Landroid/view/View;"
private const val LAUNCH_ACTIVITY = "Lorg/telegram/ui/LaunchActivity;"
private const val MESSAGES_CONTROLLER = "Lorg/telegram/messenger/MessagesController;"
private const val MESSAGES_INSTANCE = "$MESSAGES_CONTROLLER->getInstance(I)$MESSAGES_CONTROLLER"
private const val CONNECTIONS = "Lorg/telegram/tgnet/ConnectionsManager;"
private const val CONNECTIONS_INSTANCE = "$CONNECTIONS->getInstance(I)$CONNECTIONS"
private const val CONNECTIONS_SEND = "$CONNECTIONS->sendRequest(${TL_OBJECT}Lorg/telegram/tgnet/RequestDelegate;I)I"
private const val REQUEST_CALLBACK = "Lorg/telegram/tgnet/RequestDelegate;"
/** The arguments key only the chat screen's onFragmentCreate reads. */
private const val CHAT_SCREEN_KEY = "scrollToTopOnResume"
private val GOTOS = setOf(Opcode.GOTO, Opcode.GOTO_16, Opcode.GOTO_32)

@Suppress("unused")
val channelPreviewPatch = bytecodePatch(
    name = PATCH,
    description = "A private channel's invite link opens the channel to read instead of asking you to join: it joins " +
        "quietly, a Join bar at the bottom keeps the channel, and going back leaves it again. The channel's admins can see " +
        "you join and leave. Groups, links that need approval and paid channels ask as before. Starts off. Turn it on in " +
        "wbydc patches settings > Privacy.",
    default = true,
) {
    category("Privacy")
    dependsOn(settingsPatch, telegramExtensionPatch)
    compatibleWith(*AppCompatibilities.telegram())
    execute {
        val site = resolveChannelPreview()
        // Assembled on copies first, so a refusal leaves the app untouched.
        site.insert { MutableMethod(ImmutableMethod.of(it)) }
        writeChannelPreviewStubs(install = false)
        writeChannelPreviewStubs()
        site.insert { it }
        enableStatus("channelPreview")
    }
}

/**
 * Where the preview goes in. [invite] is the invite check's answer handler, which makes Telegram's
 * Join dialog at [dialogAt] with the invite in [inviteRegister], its hash in [hash] and the account
 * in its own field [account]; [scratch] is the register the dialog then goes in, [done] is where the
 * handler goes once the dialog is up, and [answer] is free there. The chat
 * screen is told about at [shownAt] in [build] and at the start of [destroy]; [start] is
 * LaunchActivity.onCreate.
 */
internal class ChannelPreviewSite(
    val invite: MutableMethod,
    val dialogAt: Int,
    val done: Int,
    val inviteRegister: Int,
    val hash: Int,
    val account: FieldReference,
    val scratch: Int,
    val answer: Int,
    val build: MutableMethod,
    val shownAt: Int,
    val destroy: MutableMethod,
    val start: MutableMethod,
) {
    /** Puts the hooks into the method [pick] returns for each, the real one or a copy. */
    fun insert(pick: (MutableMethod) -> MutableMethod) {
        val target = pick(invite)
        target.addInstructionsAtControlFlowLabel(dialogAt, """
            move-object/from16 v$scratch, p0
            iget v$scratch, v$scratch, $account
            invoke-static {v$inviteRegister, v$hash, v$scratch}, $OFFER
            move-result v$answer
            if-eqz v$answer, :hush_stock
            goto :hush_done
        """, ExternalLabel("hush_stock", target.getInstruction(dialogAt)), ExternalLabel("hush_done", target.getInstruction(done)))
        val self = build.localRegisterCount()
        pick(build).addInstructionsAtControlFlowLabel(shownAt, "invoke-static/range {v$self .. v$self}, $CHAT_SHOWN")
        val closing = destroy.localRegisterCount()
        pick(destroy).addInstructionsAtControlFlowLabel(0, "invoke-static/range {v$closing .. v$closing}, $CHAT_CLOSED")
        pick(start).addInstructionsAtControlFlowLabel(0, "invoke-static {}, $STARTED")
    }
}

/**
 * The invite check's answer handler is the one method that asks whether the invite is a peek and
 * makes a dialog from the invite and its hash; the hook goes where that dialog is made, which only
 * a link to a chat you aren't in, that isn't a peek and isn't paid, reaches. The chat screen is
 * the one whose onFragmentCreate reads [CHAT_SCREEN_KEY]; its build returns once.
 */
internal fun BytecodePatchContext.resolveChannelPreview(): ChannelPreviewSite {
    requireStatusMethod("channelPreview")
    controlHook(CHANNEL_PREVIEW, "offer", listOf(OBJECT, STRING, "I"), "Z")
    controlHook(CHANNEL_PREVIEW, "chatShown", listOf(OBJECT), "V")
    controlHook(CHANNEL_PREVIEW, "chatClosed", listOf(OBJECT), "V")
    controlHook(CHANNEL_PREVIEW, "started", emptyList(), "V")
    controlHook(CHANNEL_PREVIEW, "requestDelegate", emptyList(), "Ljava/lang/Class;")
    controlHook(CHANNEL_PREVIEW, "sendRequest", listOf("I", OBJECT, OBJECT, "I"), "Z")
    for ((reference, static) in listOf(CONNECTIONS_INSTANCE to true, CONNECTIONS_SEND to false, MESSAGES_INSTANCE to true,
        "$MESSAGES_CONTROLLER->processUpdates(Lorg/telegram/tgnet/TLRPC\$Updates;Z)V" to false,
        "$MESSAGES_CONTROLLER->deleteParticipantFromChat(JLorg/telegram/tgnet/TLRPC\$User;)V" to false)) {
        requireReachable(reference, static)
    }

    // The Join dialog: a new object made from a context, the invite, its hash and two more.
    val dialogs = mutableListOf<Triple<Method, Int, Int>>()
    forEachClassMentioning(Mention.reference(INVITE_PEEK)) { cls ->
        if (cls.origType.startsWith("Lapp/hushtelegram/")) return@forEachClassMentioning
        for (method in cls.methods) {
            val body = method.controlBody()
            if (body.none { it.opcode == Opcode.INSTANCE_OF && it.controlRef() == INVITE_PEEK }) continue
            for (made in body.indices) {
                val call = body[made].takeIf { it.opcode == Opcode.INVOKE_DIRECT || it.opcode == Opcode.INVOKE_DIRECT_RANGE }?.call()
                    ?: continue
                val parameters = call.parameterTypes.map(CharSequence::toString)
                if (call.name != "<init>" || parameters.size != 5 || parameters.take(3) != listOf(CONTEXT, TL_OBJECT, STRING)) continue
                val created = body.subList(0, made).indexOfLast {
                    it.opcode == Opcode.NEW_INSTANCE && it.controlRef() == call.definingClass.toString()
                }
                if (created >= 0) dialogs += Triple(method, created, made)
            }
        }
    }
    shape(dialogs.size == 1, "the invite's Join dialog is missing or ambiguous (${dialogs.size})")
    val (found, dialogAt, madeAt) = dialogs.single()
    val invite = tgMutableClassDefBy(found.definingClass).methods.single { it.toString() == found.toString() }
    val code = invite.controlBody()
    val flow = ControlFlow.of(invite)
    fun reaching(use: Int, register: Int) = code.indices.filter { at ->
        code[at].opcode.setsRegister() && code[at].namedRegisters().firstOrNull() == register && flow.definitionReaches(at, use, register)
    }
    shape(flow.normal.indices.none { it != dialogAt - 1 && dialogAt in flow.normal[it] } && flow.exceptional.none { dialogAt in it },
        "something jumps to where the Join dialog is made")
    // What a dialog argument holds where the hook goes: the register itself, or the one it was copied from after.
    fun holder(register: Int): Int? {
        val writes = reaching(madeAt, register)
        val write = writes.singleOrNull() ?: return null
        if (write < dialogAt) return register.takeIf { reaching(dialogAt, register) == writes }
        val copy = code[write]
        if (copy.opcode != Opcode.MOVE_OBJECT && copy.opcode != Opcode.MOVE_OBJECT_FROM16 && copy.opcode != Opcode.MOVE_OBJECT_16) return null
        val source = copy.namedRegisters()[1]
        return source.takeIf { reaching(dialogAt, source).let { it.isNotEmpty() && it == reaching(write, source) } }
    }
    val arguments = code[madeAt].namedRegisters()
    val inviteRegister = holder(arguments[2])
    val hash = holder(arguments[3])
    shape(inviteRegister != null && hash != null, "the Join dialog's invite and hash can't be followed back to the hook")
    // The account: the handler's own field it hands MessagesController.getInstance. 13.5's R8 uses its register
    // again before the dialog, so the hook reads the field into the one the new dialog is about to take.
    val accounts = code.indices.filter { code[it].opcode == Opcode.INVOKE_STATIC && code[it].controlRef() == MESSAGES_INSTANCE }
        .map { at -> reaching(at, code[at].namedRegisters()[0]).singleOrNull()?.let { code[it] } }
        .filter { it?.opcode == Opcode.IGET }.mapNotNull { it?.controlField() }
        .filter { it.definingClass == invite.definingClass }.distinctBy { it.toString() }
    shape(accounts.size == 1, "the invite's account can't be read where the Join dialog is made (${accounts.size})")
    invite.requireThisIntact(PATCH, listOf(dialogAt))
    val scratch = code[dialogAt].namedRegisters()[0]
    shape(listOf(inviteRegister!!, hash!!, scratch).all { it <= 15 } && scratch != inviteRegister && scratch != hash,
        "the Join dialog's registers are out of a call's reach")
    // Where the handler goes once the dialog is up.
    val shown = (madeAt until code.size).firstOrNull { at ->
        code[at].opcode == Opcode.INVOKE_VIRTUAL && code[at].call()?.let { it.name == "showDialog" ||
            it.parameterTypes.map(CharSequence::toString) == listOf(DIALOG) && it.returnType == DIALOG } == true
    }
    shape(shown != null && code.getOrNull(shown + 1)?.opcode in GOTOS, "the Join dialog is no longer shown and left")
    val done = flow.normal[shown!! + 1].single()
    val answer = invite.freeLocalsAt(PATCH, dialogAt, 1, highest = 255).single()

    // The chat screen.
    val screens = mutableListOf<String>()
    forEachClassMentioning(Mention.string(CHAT_SCREEN_KEY)) { cls ->
        if (cls.origType.startsWith("Lapp/hushtelegram/")) return@forEachClassMentioning
        if (cls.methods.any { it.origName == "onFragmentCreate" && it.controlBody().any { insn -> insn.controlString() == CHAT_SCREEN_KEY } }) {
            screens += cls.type
        }
    }
    shape(screens.size == 1, "the chat screen is missing or ambiguous (${screens.size})")
    val screen = tgMutableClassDefBy(screens.single())
    val base = screen.superclass?.let { tgMutableClassDefBy(it) }
    shape(base != null && listOf("arguments" to BUNDLE, "currentAccount" to "I", "fragmentView" to VIEW).all { (name, type) ->
        base.fields.any { it.origName == name && it.origType == type && !AccessFlags.STATIC.isSet(it.accessFlags) }
    }, "the chat screen's base no longer keeps its arguments, account and view")
    val build = screen.methods.singleOrNull { it.origName == "createView" && it.origParameterTypes == listOf(CONTEXT) && it.origReturnType == VIEW }
    val destroy = screen.methods.singleOrNull { it.origName == "onFragmentDestroy" && it.parameterTypes.isEmpty() && it.controlBody().isNotEmpty() }
    shape(build != null && destroy != null, "the chat screen no longer builds and closes itself")
    val returns = build!!.controlBody().indices.filter { build.controlBody()[it].opcode == Opcode.RETURN_OBJECT }
    shape(returns.size == 1, "the chat screen's build no longer returns one way (${returns.size})")
    build.requireThisIntact(PATCH, returns)

    val start = tgMutableClassDefBy(LAUNCH_ACTIVITY).methods.singleOrNull {
        it.origName == "onCreate" && it.origParameterTypes == listOf(BUNDLE) && it.controlBody().isNotEmpty()
    }
    shape(start != null, "LaunchActivity no longer creates itself")

    return ChannelPreviewSite(invite, dialogAt, done, inviteRegister, hash, accounts.single(), scratch, answer, build, returns.single(), destroy!!, start!!)
}

/** The request stubs: Telegram's callback type, and sending through the account's ConnectionsManager. */
internal fun BytecodePatchContext.writeChannelPreviewStubs(install: Boolean = true) {
    writeStub(CHANNEL_PREVIEW, "requestDelegate", 1, """
        const-class v0, $REQUEST_CALLBACK
        return-object v0
    """, install)
    writeStub(CHANNEL_PREVIEW, "sendRequest", 5, """
        invoke-static { p0 }, $CONNECTIONS_INSTANCE
        move-result-object v0
        check-cast p1, $TL_METHOD
        check-cast p2, $REQUEST_CALLBACK
        invoke-virtual { v0, p1, p2, p3 }, $CONNECTIONS_SEND
        const/4 v0, 0x1
        return v0
    """, install)
}

private fun shape(ok: Boolean, what: String) {
    if (!ok) throw PatchException("$PATCH: $what (before editing)")
}
