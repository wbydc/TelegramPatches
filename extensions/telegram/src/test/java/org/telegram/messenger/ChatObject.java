/*
 * Copyright 2026 HushTelegram contributors
 * https://github.com/SysAdminDoc/HushTelegram
 */
package org.telegram.messenger;

import org.telegram.tgnet.TLRPC;

/** Test stand-in for the chat helpers Keep deleted messages asks by name. */
public final class ChatObject {
    private ChatObject() { }

    public static boolean isChannel(TLRPC.Chat chat) {
        return chat instanceof TLRPC.TL_channel;
    }

    public static boolean isMegagroup(TLRPC.Chat chat) {
        return chat != null && chat.megagroup;
    }

    public static boolean isNotInChat(TLRPC.Chat chat) {
        return chat == null || chat.left || chat.kicked || chat instanceof TLRPC.TL_channelForbidden;
    }
}
