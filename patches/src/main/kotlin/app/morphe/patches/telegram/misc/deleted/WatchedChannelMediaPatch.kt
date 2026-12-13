/*
 * Copyright 2026 HushTelegram contributors
 * https://github.com/SysAdminDoc/HushTelegram
 */
package app.morphe.patches.telegram.misc.deleted

import app.morphe.patcher.extensions.InstructionExtensions.getInstruction
import app.morphe.patcher.patch.BytecodePatchContext
import app.morphe.patcher.patch.bytecodePatch
import app.morphe.patcher.util.proxy.mutableTypes.MutableMethod
import app.morphe.patcher.util.smali.ExternalLabel
import app.morphe.patches.telegram.misc.extension.EXTENSION_PACKAGE
import app.morphe.patches.telegram.misc.extension.telegramExtensionPatch
import app.morphe.patches.telegram.misc.extension.writeStub
import app.morphe.patches.telegram.misc.localcontrols.controlHook
import app.morphe.patches.telegram.misc.localcontrols.controlMembers
import app.morphe.patches.telegram.misc.localcontrols.controlRef
import app.morphe.patches.telegram.misc.localcontrols.controlShape
import app.morphe.patches.telegram.misc.localcontrols.controlSingle
import app.morphe.patches.telegram.misc.messagemenu.messageMenuBuilders
import app.morphe.patches.telegram.misc.settings.settingsPatch
import app.morphe.patches.telegram.misc.translate.ChatHeader
import app.morphe.patches.telegram.misc.translate.resolveChatHeader
import app.morphe.util.names.addInstructions
import app.morphe.util.names.addInstructionsWithLabels
import app.morphe.util.names.origDescriptor
import app.morphe.util.names.tgMutableClassDefBy
import com.android.tools.smali.dexlib2.AccessFlags
import com.android.tools.smali.dexlib2.immutable.ImmutableMethod

internal const val WATCH_CHANNEL_MEDIA_ITEM = -65
private const val EXTENSION = "$EXTENSION_PACKAGE/misc/WatchedChannelMedia;"
private const val OBJECT = "Ljava/lang/Object;"
private const val STRING = "Ljava/lang/String;"
private const val CHAT_OBJECT = "Lorg/telegram/messenger/ChatObject;"
private const val TL_CHAT = "Lorg/telegram/tgnet/TLRPC\$Chat;"
private const val TL_MESSAGE = "Lorg/telegram/tgnet/TLRPC\$Message;"
private const val TL_PEER = "Lorg/telegram/tgnet/TLRPC\$Peer;"
private const val NOTIFICATION_GETTER = "Lorg/telegram/messenger/BaseController;->getNotificationCenter()$NOTIFICATION_CENTER"

internal val watchedChannelMediaPatch = bytecodePatch {
    dependsOn(settingsPatch, telegramExtensionPatch)
    execute {
        requireWatchMembers()
        val delivery = resolveLiveDelivery()
        val (chat, _) = messageMenuBuilders().controlSingle("message menu builder")
        val chatClass = tgMutableClassDefBy(chat)
        controlShape(AccessFlags.PUBLIC.isSet(chatClass.accessFlags), "the chat screen is inaccessible")
        val header = resolveChatHeader(chat, chatClass, "Keep deleted messages")

        fun MutableMethod.copy() = MutableMethod(ImmutableMethod.of(this))
        insertWatchHooks(delivery.copy(), header.visibility.copy(), header.delegate.copy())
        writeWatchStubs(chat, header, install = false)
        writeWatchStubs(chat, header, install = true)
        insertWatchHooks(delivery, header.visibility, header.delegate)
    }
}

private fun BytecodePatchContext.requireWatchMembers() {
    controlHook(EXTENSION, "onMessages", listOf(OBJECT, "I", "J", OBJECT), "V")
    controlHook(EXTENSION, "headerMenu", listOf(OBJECT), "V")
    controlHook(EXTENSION, "headerClick", listOf(OBJECT, "I"), "Z")
    controlHook(EXTENSION, "hasHeader", listOf(OBJECT), "Z")
    controlHook(EXTENSION, "addHeaderItem", listOf(OBJECT, "I", "I", STRING), OBJECT)
    controlHook(EXTENSION, "setHeaderText", listOf(OBJECT, STRING), "V")
    controlHook(EXTENSION, "chatOf", listOf(OBJECT), OBJECT)
    controlHook(EXTENSION, "dialogId", listOf(OBJECT), "J")
    controlHook(EXTENSION, "account", listOf(OBJECT), "I")

    // Keep deleted messages already checks the account, channel lookup and native downloads.
    controlMembers(CHAT_OBJECT, "static isMegagroup($TL_CHAT)Z", "static isNotInChat($TL_CHAT)Z")
    controlMembers(MESSAGE_OBJECT, "messageOwner:$TL_MESSAGE")
    controlMembers(TL_MESSAGE, "id:I", "peer_id:$TL_PEER", "send_state:I")
    controlMembers(TL_PEER, "channel_id:J")
    controlMembers("Lorg/telegram/tgnet/TLRPC\$TL_messageMediaPhoto;")
    controlMembers("Lorg/telegram/tgnet/TLRPC\$TL_messageMediaDocument;")
}

// Unlike the notification controller, this reaches live deliveries in muted and already-read chats.
private fun BytecodePatchContext.resolveLiveDelivery(): MutableMethod =
    tgMutableClassDefBy(MESSAGES_CONTROLLER).methods.filter { method ->
        if (method.origDescriptor != "(IJLjava/util/ArrayList;)Z" || !AccessFlags.PUBLIC.isSet(method.accessFlags) ||
            !AccessFlags.FINAL.isSet(method.accessFlags) || AccessFlags.STATIC.isSet(method.accessFlags)) return@filter false
        val implementation = method.implementation ?: return@filter false
        if (implementation.registerCount < 5) return@filter false
        var getsCenter = false
        var posts = 0
        for (instruction in implementation.instructions) when (instruction.controlRef()) {
            NOTIFICATION_GETTER -> getsCenter = true
            POST_NOTIFICATION -> posts++
        }
        getsCenter && posts == 4
    }.controlSingle("live message delivery in Keep deleted messages")

private fun insertWatchHooks(delivery: MutableMethod, visibility: MutableMethod, delegate: MutableMethod) {
    val last = delivery.implementation!!.registerCount - 1
    delivery.addInstructions(0, "invoke-static/range {v${last - 4} .. v$last}, $EXTENSION->onMessages(${OBJECT}IJ$OBJECT)V")

    val self = visibility.implementation!!.registerCount - 1
    visibility.addInstructions(0, "invoke-static/range {v$self .. v$self}, $EXTENSION->headerMenu($OBJECT)V")

    val first = delegate.implementation!!.registerCount - 2
    delegate.addInstructionsWithLabels(0, """
        invoke-static/range {v$first .. v${first + 1}}, $EXTENSION->headerClick(${OBJECT}I)Z
        move-result v0
        if-eqz v0, :hush_next
        return-void
    """, ExternalLabel("hush_next", delegate.getInstruction(0)))
}

private fun BytecodePatchContext.writeWatchStubs(chat: String, header: ChatHeader, install: Boolean) {
    fun stub(name: String, registers: Int, smali: String) = writeStub(EXTENSION, name, registers, smali, install)

    stub("hasHeader", 2, """
        check-cast p0, $chat
        iget-object v0, p0, ${header.translateItem}
        instance-of v0, v0, ${header.translateItem.type}
        return v0
    """)
    stub("addHeaderItem", 5, """
        check-cast p0, $chat
        iget-object v0, p0, ${header.headerItem}
        invoke-virtual {v0, p1, p2, p3}, ${header.lazyAdd}
        move-result-object v0
        return-object v0
    """)
    stub("setHeaderText", 2, """
        check-cast p0, ${header.lazyAdd.returnType}
        invoke-virtual {p0, p1}, ${header.setHeaderText}
        return-void
    """)
    stub("chatOf", 2, """
        check-cast p0, ${header.outer.definingClass}
        iget-object v0, p0, ${header.outer}
        return-object v0
    """)
    stub("dialogId", 3, """
        check-cast p0, $chat
        invoke-virtual {p0}, ${header.dialogGetter}
        move-result-wide v0
        return-wide v0
    """)
    stub("account", 2, """
        check-cast p0, $chat
        invoke-virtual {p0}, ${header.accountGetter}
        move-result v0
        return v0
    """)
}
