/*
 * Copyright 2026 HushTelegram contributors
 * https://github.com/SysAdminDoc/HushTelegram
 */
package app.morphe.patches.telegram.misc.restrictions

import app.morphe.util.names.addInstructionsWithLabels
import app.morphe.patcher.extensions.InstructionExtensions.getInstruction
import app.morphe.patcher.patch.BytecodePatchContext
import app.morphe.patcher.patch.bytecodePatch
import app.morphe.patcher.util.proxy.mutableTypes.MutableMethod
import app.morphe.patcher.util.smali.ExternalLabel
import app.morphe.patches.shared.compat.AppCompatibilities
import app.morphe.patches.telegram.misc.extension.EXTENSION_PACKAGE
import app.morphe.patches.telegram.misc.extension.enableStatus
import app.morphe.patches.telegram.misc.extension.requireStatusMethod
import app.morphe.patches.telegram.misc.extension.telegramExtensionPatch
import app.morphe.patches.telegram.misc.localcontrols.controlBody
import app.morphe.patches.telegram.misc.localcontrols.controlHook
import app.morphe.patches.telegram.misc.localcontrols.controlRef
import app.morphe.patches.telegram.misc.localcontrols.controlShape
import app.morphe.patches.telegram.misc.localcontrols.controlSingle
import app.morphe.patches.telegram.misc.settings.settingsPatch
import app.morphe.util.names.origString
import app.morphe.util.names.tgMutableClassDefByOrNull
import com.android.tools.smali.dexlib2.AccessFlags
import com.android.tools.smali.dexlib2.iface.instruction.ReferenceInstruction
import com.android.tools.smali.dexlib2.iface.reference.StringReference
import com.android.tools.smali.dexlib2.immutable.ImmutableMethod

internal const val RESTRICTIONS = "$EXTENSION_PACKAGE/misc/Restrictions;"
internal const val MESSAGES_CONTROLLER = "Lorg/telegram/messenger/MessagesController;"
internal const val GET_RESTRICTION_REASON = "$MESSAGES_CONTROLLER->getRestrictionReason(Ljava/util/ArrayList;)Ljava/lang/String;"
private const val RESTRICTION_REASON = "Lorg/telegram/tgnet/TLRPC\$RestrictionReason;"

@Suppress("unused")
val showRestrictedPatch = bytecodePatch(
    name = "Show restricted channels",
    description = "Opens channels, groups, bots and posts that Telegram's Android app blocks with a notice like " +
        "\"This channel can't be displayed\", when the server still sends them. Telegram's 18+ filter and what the server " +
        "itself withholds stay as they are. Starts off and applies after a restart. Turn it on in HushTelegram settings > " +
        "Chat list.",
    default = true,
) {
    category("Chats")
    dependsOn(settingsPatch, telegramExtensionPatch)
    compatibleWith(*AppCompatibilities.telegram())
    execute {
        val reason = resolveShowRestricted()
        // Assembled on a copy first, so a refusal leaves the app untouched.
        insertRestrictionAnswer(MutableMethod(ImmutableMethod.of(reason)))
        insertRestrictionAnswer(reason)
        enableStatus("showRestricted")
    }
}

/** With the switch on there's no reason to show, so every caller takes its unrestricted path. */
internal fun insertRestrictionAnswer(target: MutableMethod) {
    target.addInstructionsWithLabels(0, """
        invoke-static {}, $RESTRICTIONS->ignore()Z
        move-result v0
        if-eqz v0, :hush_stock
        const/4 v0, 0x0
        return-object v0
    """, ExternalLabel("hush_stock", target.getInstruction(0)))
}

/**
 * MessagesController.getRestrictionReason picks the first restriction that applies to Android from a
 * chat's, user's or message's list and returns its text, or null. Opening a chat, a message's text, the
 * chat list preview and the photo viewer all ask it, so it's the one place the app decides. It skips
 * the `sensitive` reason itself, which Telegram's 18+ setting handles elsewhere.
 */
internal fun BytecodePatchContext.resolveShowRestricted(): MutableMethod {
    requireStatusMethod("showRestricted")
    controlHook(RESTRICTIONS, "ignore", listOf(), "Z")
    val controller = tgMutableClassDefByOrNull(MESSAGES_CONTROLLER)
    controlShape(controller != null, "MessagesController is missing")
    val reason = controller!!.methods.filter { it.origString() == GET_RESTRICTION_REASON }.controlSingle("restriction reason")
    controlShape(!AccessFlags.STATIC.isSet(reason.accessFlags) && reason.implementation!!.registerCount >= 2,
        "the restriction reason has no register to answer in")
    val body = reason.controlBody()
    val strings = body.mapNotNull { ((it as? ReferenceInstruction)?.reference as? StringReference)?.string }.toSet()
    controlShape(body.any { it.controlRef() == "$RESTRICTION_REASON->platform:Ljava/lang/String;" } &&
        body.any { it.controlRef() == "$RESTRICTION_REASON->text:Ljava/lang/String;" } &&
        "android" in strings && "sensitive" in strings,
        "the restriction reason no longer picks Android's restriction and skips the sensitive one")
    return reason
}
