/*
 * Copyright 2026 HushTelegram contributors
 * https://github.com/SysAdminDoc/HushTelegram
 */
package app.hushtelegram.extension.telegram.misc;

import android.content.Context;
import android.content.SharedPreferences;
import app.hushtelegram.extension.shared.L10n;
import app.hushtelegram.extension.shared.Utils;
import app.hushtelegram.extension.shared.diagnostics.HookStatus;
import app.hushtelegram.extension.telegram.settings.FamilyNames;
import java.lang.ref.WeakReference;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.List;
import java.util.Map;
import java.util.WeakHashMap;

public final class WatchedChannelMedia {
    private WatchedChannelMedia() {}

    private static final int ITEM = -65;
    private static final String PREFS = "hushtelegram_watched_channel_media";
    private static final Object LOCK = new Object();
    private static final Map<Object, WeakReference<Object>> ITEMS = new WeakHashMap<>();
    private static Telegram telegram; // Guarded by LOCK, like ITEMS and watch changes.

    /** Called on Telegram's UI thread when it delivers new messages to a dialog. */
    public static void onMessages(Object controller, int mode, long dialogId, Object messages) {
        if (mode != 0 || dialogId >= 0 || !(messages instanceof List<?>)
                || ((List<?>) messages).isEmpty() || !KeepDeleted.on()) return;
        try {
            synchronized (LOCK) {
                String key = key(controller, dialogId);
                if (key == null || !prefs().getBoolean(key, false) || !eligibleChannel(controller, dialogId)) return;
                Telegram host = telegram();
                KeepDeletedBridge.MediaLoader downloads = null;
                for (Object item : (List<?>) messages) {
                    Object raw = host.incoming(item, -dialogId);
                    if (raw == null) continue;
                    Object media = host.media.get(raw);
                    if (!(host.photo.isInstance(media) || host.document.isInstance(media))) continue;
                    if (downloads == null) downloads = new KeepDeletedBridge.MediaLoader(controller, Long.MAX_VALUE);
                    // FileLoader queues the transfers and deduplicates requests already in flight.
                    downloads.save(raw, media);
                }
            }
        } catch (Throwable failure) {
            HookStatus.threw(FamilyNames.KEEP_DELETED_MESSAGES, "watched channel media", failure);
        }
    }

    public static void headerMenu(Object chat) {
        try {
            if (chat == null || !hasHeader(chat) || Utils.getContext() == null) return;
            long dialog = dialogId(chat);
            if (dialog >= 0) return;
            Object controller = controller(chat);
            synchronized (LOCK) {
                String key = key(controller, dialog);
                if (key == null) return;
                boolean watching = prefs().getBoolean(key, false);
                if (!watching && !eligibleChannel(controller, dialog)) return;
                Object item = item(chat);
                if (item == null) {
                    item = addHeaderItem(chat, ITEM, icon(), title(watching));
                    if (item != null) ITEMS.put(chat, new WeakReference<>(item));
                } else {
                    setHeaderText(item, title(watching));
                }
            }
        } catch (Throwable failure) {
            HookStatus.threw(FamilyNames.KEEP_DELETED_MESSAGES, "watch channel menu", failure);
        }
    }

    public static boolean headerClick(Object delegate, int id) {
        if (id != ITEM) return false;
        try {
            Object chat = chatOf(delegate);
            Choice result = chat == null ? Choice.UNAVAILABLE : flip(controller(chat), dialogId(chat));
            if (result == Choice.DISABLED) {
                Utils.showToastShort(L10n.t("Turn on Keep deleted messages to watch channel media."));
            } else if (result == Choice.UNAVAILABLE) {
                failed();
            } else {
                synchronized (LOCK) {
                    Object item = item(chat);
                    if (item != null) setHeaderText(item, title(result == Choice.WATCHING));
                }
            }
        } catch (Throwable failure) {
            HookStatus.threw(FamilyNames.KEEP_DELETED_MESSAGES, "watch channel choice", failure);
            failed();
        }
        return true;
    }

    enum Choice { WATCHING, STOPPED, DISABLED, UNAVAILABLE }

    static Choice flip(Object controller, long dialog) throws Exception {
        synchronized (LOCK) {
            String key = key(controller, dialog);
            if (key == null) return Choice.UNAVAILABLE;
            SharedPreferences prefs = prefs();
            if (prefs.getBoolean(key, false)) {
                prefs.edit().remove(key).apply();
                return Choice.STOPPED;
            }
            if (!eligibleChannel(controller, dialog)) return Choice.UNAVAILABLE;
            if (!KeepDeleted.on()) return Choice.DISABLED;
            prefs.edit().putBoolean(key, true).apply();
            return Choice.WATCHING;
        }
    }

    private static String key(Object controller, long dialog) throws Exception {
        if (controller == null || dialog >= 0) return null;
        Object config = KeepDeletedBridge.call(controller, "getUserConfig");
        if (config == null || !Boolean.TRUE.equals(KeepDeletedBridge.call(config, "isClientActivated"))) return null;
        long user = (Long) KeepDeletedBridge.call(config, "getClientUserId");
        return user > 0 ? user + ":" + dialog : null;
    }

    private static boolean eligibleChannel(Object controller, long dialog) throws Exception {
        Object chat = KeepDeletedBridge.method(controller.getClass(), "getChat", Long.class).invoke(controller, -dialog);
        if (chat == null) return false;
        Telegram host = telegram();
        return Boolean.TRUE.equals(host.isChannel.invoke(null, chat))
                && !Boolean.TRUE.equals(host.isMegagroup.invoke(null, chat))
                && !Boolean.TRUE.equals(host.isNotInChat.invoke(null, chat));
    }

    private static Object controller(Object chat) throws Exception {
        int account = account(chat);
        if (account < 0 || account >= Accounts.MAX) return null;
        Class<?> controllers = Class.forName("org.telegram.messenger.MessagesController");
        return KeepDeletedBridge.method(controllers, "getInstance", int.class).invoke(null, account);
    }

    private static SharedPreferences prefs() {
        return Utils.getContext().getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }

    private static Object item(Object chat) {
        WeakReference<Object> ref = ITEMS.get(chat);
        return ref == null ? null : ref.get();
    }

    private static String title(boolean watching) {
        return watching ? L10n.t("Stop watching channel media") : L10n.t("Watch channel media");
    }

    private static void failed() {
        Utils.showToastShort(L10n.t("Couldn’t update channel media watching."));
    }

    private static int icon() {
        Context context = Utils.getContext();
        return context.getResources().getIdentifier("msg_media", "drawable", context.getPackageName());
    }

    private static Telegram telegram() throws Exception {
        if (telegram == null) telegram = new Telegram();
        return telegram;
    }

    private static final class Telegram {
        final Method isChannel, isMegagroup, isNotInChat;
        final Field messageOwner, peer, channelId, id, out, sendState, media;
        final Class<?> messageObject, photo, document;

        Telegram() throws Exception {
            Class<?> chats = Class.forName("org.telegram.messenger.ChatObject");
            Class<?> chat = Class.forName("org.telegram.tgnet.TLRPC$Chat");
            Class<?> message = Class.forName("org.telegram.tgnet.TLRPC$Message");
            Class<?> peerType = Class.forName("org.telegram.tgnet.TLRPC$Peer");
            messageObject = Class.forName("org.telegram.messenger.MessageObject");
            photo = Class.forName("org.telegram.tgnet.TLRPC$TL_messageMediaPhoto");
            document = Class.forName("org.telegram.tgnet.TLRPC$TL_messageMediaDocument");
            isChannel = HostNames.method(chats, "isChannel", chat);
            isMegagroup = HostNames.method(chats, "isMegagroup", chat);
            isNotInChat = HostNames.method(chats, "isNotInChat", chat);
            messageOwner = HostNames.field(messageObject, "messageOwner");
            peer = HostNames.field(message, "peer_id");
            channelId = HostNames.field(peerType, "channel_id");
            id = HostNames.field(message, "id");
            out = HostNames.field(message, "out");
            sendState = HostNames.field(message, "send_state");
            media = HostNames.field(message, "media");
        }

        Object incoming(Object item, long channel) throws IllegalAccessException {
            if (!messageObject.isInstance(item)) return null;
            Object message = messageOwner.get(item);
            if (message == null || id.getInt(message) <= 0 || out.getBoolean(message) || sendState.getInt(message) != 0) return null;
            Object target = peer.get(message);
            return target != null && channelId.getLong(target) == channel ? message : null;
        }
    }

    // Stubs. The patch writes their bodies.
    public static boolean hasHeader(Object chat) { return false; }
    public static Object addHeaderItem(Object chat, int id, int icon, String text) { return null; }
    public static void setHeaderText(Object item, String text) {}
    public static Object chatOf(Object delegate) { return null; }
    public static long dialogId(Object chat) { return 0; }
    public static int account(Object chat) { return -1; }
}
