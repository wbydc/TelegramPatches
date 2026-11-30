/*
 * Copyright 2026 HushTelegram contributors
 * https://github.com/SysAdminDoc/HushTelegram
 */
package app.hushtelegram.extension.telegram.misc;

import android.content.Context;
import android.content.Intent;
import android.net.Uri;
import android.os.Bundle;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.TextView;

import androidx.annotation.Nullable;

import java.lang.reflect.Field;
import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import app.hushtelegram.extension.shared.L10n;
import app.hushtelegram.extension.shared.Utils;
import app.hushtelegram.extension.shared.diagnostics.HookStatus;
import app.hushtelegram.extension.shared.settings.preference.SharedPrefCategory;
import app.hushtelegram.extension.telegram.settings.FamilyNames;
import app.hushtelegram.extension.telegram.settings.Settings;

/**
 * A private channel's invite link joins quietly and opens the channel instead of Telegram's Join
 * dialog. A Join bar at the bottom of the channel keeps the membership; closing the channel
 * without it leaves again, and a preview the app was killed in is left on the next start. Groups,
 * links that need an admin's approval and paid channels keep Telegram's dialog. Off by default.
 */
public final class ChannelPreview {
    private ChannelPreview() {}

    private static final String BAR_TAG = "hushtelegram_channel_preview_join";

    /**
     * ConnectionsManager.RequestFlagFailOnServerErrors, which Telegram's own Join button sends. Without
     * it a FLOOD_WAIT_X answer is held back and the join re-sent X seconds later, so the tap seems dead.
     */
    static final int JOIN_FLAGS = 2;

    /** No flags: the leave on start is retried in the background until Telegram takes it. */
    static final int LEAVE_FLAGS = 0;

    /** What an invite says about its chat. */
    static final class Invite {
        final boolean channel;
        final boolean megagroup;
        final boolean approval;
        final boolean paid;

        Invite(boolean channel, boolean megagroup, boolean approval, boolean paid) {
            this.channel = channel;
            this.megagroup = megagroup;
            this.approval = approval;
            this.paid = paid;
        }
    }

    /** A channel joined for a preview: its account, its id and the access hash that leaves it. */
    static final class Preview {
        final int account;
        final long chat;
        final long accessHash;

        Preview(int account, long chat, long accessHash) {
            this.account = account;
            this.chat = chat;
            this.accessHash = accessHash;
        }

        boolean same(int account, long chat) {
            return this.account == account && this.chat == chat;
        }
    }

    /** Telegram's answer to the quiet join. */
    interface Joined {
        void joined(long chat, long accessHash);

        void failed(@Nullable String code);
    }

    /** What this needs from Telegram. A test answers it itself. */
    interface Telegram {
        /** The account the app is showing. */
        int selected();

        Invite read(Object invite) throws ReflectiveOperationException;

        /** Sends messages.importChatInvite and hands the updates to Telegram; [answer] hears on the main thread. */
        void join(int account, String hash, Joined answer) throws ReflectiveOperationException;

        /** Opens the invite link again, which now finds the channel joined and opens it. */
        void open(String hash);

        /** Leaves the channel, through the open chat's own controller when [onScreen], else by a plain request. */
        void leave(Preview preview, boolean onScreen) throws ReflectiveOperationException;

        /** The chat screen's chat id, or 0. */
        long chatOf(Object screen) throws ReflectiveOperationException;

        int accountOf(Object screen) throws ReflectiveOperationException;

        /** The chat screen's view, or null. */
        @Nullable View viewOf(Object screen) throws ReflectiveOperationException;

        /** Runs [task] on the main thread after what's running now. */
        void post(Runnable task);

        void showBar(View root, Runnable join);

        void dropBar(View root);

        String stored();

        void store(String previews);

        void toast(String text);
    }

    static Telegram telegram = new Stubs();

    private static final Map<String, Integer> openScreens = new HashMap<>();
    private static boolean started;

    static boolean active() {
        HookStatus.invoked(FamilyNames.CHANNEL_PREVIEW);
        try {
            return Utils.settingsReady() && Settings.CHANNEL_PREVIEW.get();
        } catch (Throwable failure) {
            HookStatus.threw(FamilyNames.CHANNEL_PREVIEW, "switch", failure);
            return false;
        }
    }

    /** Forgets the open screens and the start. */
    static void reset() {
        openScreens.clear();
        started = false;
    }

    static boolean previewable(Invite invite) {
        return invite.channel && !invite.megagroup && !invite.approval && !invite.paid;
    }

    /**
     * Asked where Telegram would show its Join dialog for [invite].
     *
     * @return true when this took the link: the channel is being joined for a preview
     */
    public static boolean offer(Object invite, String hash, int account) {
        try {
            if (invite == null || hash == null || hash.isEmpty() || !active()) return false;
            Telegram host = telegram;
            // The link opens again in the account the app shows, so another account's link stays Telegram's.
            if (account != host.selected() || !previewable(host.read(invite))) return false;
            host.join(account, hash, new Joined() {
                @Override public void joined(long chat, long accessHash) {
                    List<Preview> previews = load();
                    previews.add(new Preview(account, chat, accessHash));
                    save(previews);
                    HookStatus.counted(FamilyNames.CHANNEL_PREVIEW, "channel previewed");
                    host.open(hash);
                }

                @Override public void failed(@Nullable String code) {
                    host.toast(L10n.t("The channel couldn't be opened for a preview.")
                            + (code == null ? "" : " (" + code + ")"));
                    HookStatus.counted(FamilyNames.CHANNEL_PREVIEW, "join refused");
                }
            });

            return true;
        } catch (Throwable failure) {
            HookStatus.threw(FamilyNames.CHANNEL_PREVIEW, "invite", failure);
            return false;
        }
    }

    /** Called as a chat screen finishes building its view: a previewed channel gets its Join bar. */
    public static void chatShown(Object screen) {
        try {
            if (screen == null) return;
            Telegram host = telegram;
            Preview preview = find(host.accountOf(screen), host.chatOf(screen));
            View root = preview == null ? null : host.viewOf(screen);
            if (root == null) return;
            String key = key(preview);
            Integer open = openScreens.get(key);
            openScreens.put(key, open == null ? 1 : open + 1);
            host.showBar(root, () -> join(preview, root));
        } catch (Throwable failure) {
            HookStatus.threw(FamilyNames.CHANNEL_PREVIEW, "chat shown", failure);
        }
    }

    /** Called as a chat screen closes: the last screen of a previewed channel leaves it. */
    public static void chatClosed(Object screen) {
        try {
            if (screen == null) return;
            Telegram host = telegram;
            Preview preview = find(host.accountOf(screen), host.chatOf(screen));
            if (preview == null) return;
            String key = key(preview);
            Integer open = openScreens.get(key);
            if (open != null && open > 1) {
                openScreens.put(key, open - 1);
                return;
            }
            openScreens.remove(key);
            forget(preview);
            host.leave(preview, true);
            HookStatus.counted(FamilyNames.CHANNEL_PREVIEW, "left after preview");
        } catch (Throwable failure) {
            HookStatus.threw(FamilyNames.CHANNEL_PREVIEW, "chat closed", failure);
        }
    }

    /**
     * Called as the app's main activity starts being created: once per process, previews the app
     * was killed in are left, after the activity has set up Telegram's connections.
     */
    public static void started() {
        try {
            if (started) return;
            started = true;
            Telegram host = telegram;
            host.post(() -> {
                try {
                    List<Preview> leftover = load();
                    if (leftover.isEmpty()) return;
                    save(new ArrayList<>());
                    for (Preview preview : leftover) {
                        host.leave(preview, false);
                        HookStatus.counted(FamilyNames.CHANNEL_PREVIEW, "left on start");
                    }
                } catch (Throwable failure) {
                    HookStatus.threw(FamilyNames.CHANNEL_PREVIEW, "start", failure);
                }
            });
        } catch (Throwable failure) {
            HookStatus.threw(FamilyNames.CHANNEL_PREVIEW, "start", failure);
        }
    }

    private static void join(Preview preview, View root) {
        try {
            openScreens.remove(key(preview));
            forget(preview);
            telegram.dropBar(root);
            HookStatus.counted(FamilyNames.CHANNEL_PREVIEW, "joined from preview");
        } catch (Throwable failure) {
            HookStatus.threw(FamilyNames.CHANNEL_PREVIEW, "join", failure);
        }
    }

    @Nullable
    private static Preview find(int account, long chat) {
        if (chat == 0) return null;
        for (Preview preview : load()) if (preview.same(account, chat)) return preview;
        return null;
    }

    private static void forget(Preview preview) {
        List<Preview> previews = load();
        previews.removeIf(each -> each.same(preview.account, preview.chat));
        save(previews);
    }

    private static String key(Preview preview) {
        return preview.account + ":" + preview.chat;
    }

    /** The stored previews: {@code account:chat:accessHash} joined by commas, skipping anything damaged. */
    static List<Preview> parse(@Nullable String stored) {
        List<Preview> previews = new ArrayList<>();
        if (stored == null || stored.isEmpty()) return previews;
        for (String part : stored.split(",")) {
            String[] fields = part.split(":");
            if (fields.length != 3) continue;
            try {
                previews.add(new Preview(Integer.parseInt(fields[0]), Long.parseLong(fields[1]), Long.parseLong(fields[2])));
            } catch (NumberFormatException damaged) {
                // A damaged entry can't be left; the rest still can.
            }
        }

        return previews;
    }

    static String format(List<Preview> previews) {
        StringBuilder text = new StringBuilder();
        for (Preview preview : previews) {
            if (text.length() > 0) text.append(',');
            text.append(preview.account).append(':').append(preview.chat).append(':').append(preview.accessHash);
        }

        return text.toString();
    }

    /**
     * The updates in importChatInvite's answer: newer layers wrap them in TL_chatInviteJoinResultOk,
     * older ones answer with them. Null for anything else, like a bot check the join waits on.
     */
    @Nullable
    static Object updatesOf(Object response) throws ReflectiveOperationException {
        String tlrpc = "org.telegram.tgnet.TLRPC$";
        if (Class.forName(tlrpc + "Updates").isInstance(response)) return response;
        if (!response.getClass().getName().equals(tlrpc + "TL_chatInviteJoinResultOk")) return null;

        return HostNames.field(response.getClass(), "updates").get(response);
    }

    private static List<Preview> load() {
        return parse(telegram.stored());
    }

    private static void save(List<Preview> previews) {
        telegram.store(format(previews));
    }

    private static final class Stubs implements Telegram {
        private static final String TLRPC = "org.telegram.tgnet.TLRPC$";
        private static final String MESSAGES = "org.telegram.messenger.MessagesController";
        private static final String USER_CONFIG = "org.telegram.messenger.UserConfig";

        @Nullable private SharedPrefCategory prefs;

        @Override public int selected() { return Accounts.selected(); }

        @Override public Invite read(Object invite) throws ReflectiveOperationException {
            return new Invite(flag(invite, "channel"), flag(invite, "megagroup"), flag(invite, "request_needed"),
                    HostNames.field(invite.getClass(), "subscription_pricing").get(invite) != null);
        }

        @Override public void join(int account, String hash, Joined answer) throws ReflectiveOperationException {
            ClassLoader loader = ChannelPreview.class.getClassLoader();
            Object request = Class.forName(TLRPC + "TL_messages_importChatInvite", true, loader).getConstructor().newInstance();
            HostNames.field(request.getClass(), "hash").set(request, hash);
            send(account, request, JOIN_FLAGS, (response, code) -> {
                long[] chat = null;
                if (response != null) {
                    try {
                        Object updates = updatesOf(response);
                        if (updates != null) {
                            processUpdates(account, updates);
                            chat = firstChat(updates);
                        }
                    } catch (ReflectiveOperationException | RuntimeException failure) {
                        HookStatus.threw(FamilyNames.CHANNEL_PREVIEW, "join answer", failure);
                    }
                }
                long[] found = chat;
                Utils.runOnMainThread(() -> {
                    if (found == null) answer.failed(code);
                    else answer.joined(found[0], found[1]);
                });
            });
        }

        @Override public void open(String hash) {
            Context context = Utils.getContext();
            Intent intent = new Intent(Intent.ACTION_VIEW, Uri.parse("tg://join?invite=" + Uri.encode(hash)));
            intent.setClassName(context.getPackageName(), "org.telegram.ui.LaunchActivity");
            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            context.startActivity(intent);
        }

        @Override public void leave(Preview preview, boolean onScreen) throws ReflectiveOperationException {
            if (onScreen) {
                Object user = HostNames.method(Class.forName(USER_CONFIG), "getCurrentUser")
                        .invoke(HostNames.method(Class.forName(USER_CONFIG), "getInstance", int.class).invoke(null, preview.account));
                if (user != null) {
                    Object controller = controller(preview.account);
                    HostNames.method(controller.getClass(), "deleteParticipantFromChat", long.class, Class.forName(TLRPC + "User"))
                            .invoke(controller, preview.chat, user);
                    return;
                }
            }
            ClassLoader loader = ChannelPreview.class.getClassLoader();
            Object channel = Class.forName(TLRPC + "TL_inputChannel", true, loader).getConstructor().newInstance();
            HostNames.field(channel.getClass(), "channel_id").setLong(channel, preview.chat);
            HostNames.field(channel.getClass(), "access_hash").setLong(channel, preview.accessHash);
            Object request = Class.forName(TLRPC + "TL_channels_leaveChannel", true, loader).getConstructor().newInstance();
            HostNames.field(request.getClass(), "channel").set(request, channel);
            send(preview.account, request, LEAVE_FLAGS, (response, code) -> {
                if (response == null) return;
                try {
                    processUpdates(preview.account, response);
                } catch (ReflectiveOperationException | RuntimeException failure) {
                    HookStatus.threw(FamilyNames.CHANNEL_PREVIEW, "leave answer", failure);
                }
            });
        }

        @Override public long chatOf(Object screen) throws ReflectiveOperationException {
            Object arguments = inherited(screen, "arguments").get(screen);
            return arguments instanceof Bundle ? ((Bundle) arguments).getLong("chat_id", 0) : 0;
        }

        @Override public int accountOf(Object screen) throws ReflectiveOperationException {
            return inherited(screen, "currentAccount").getInt(screen);
        }

        @Nullable @Override public View viewOf(Object screen) throws ReflectiveOperationException {
            Object view = inherited(screen, "fragmentView").get(screen);
            return view instanceof View ? (View) view : null;
        }

        @Override public void post(Runnable task) { Utils.runOnMainThread(task); }

        @Override public void showBar(View root, Runnable join) {
            if (!(root instanceof FrameLayout) || root.findViewWithTag(BAR_TAG) != null) return;
            Context context = root.getContext();
            TextView bar = new TextView(context);
            bar.setTag(BAR_TAG);
            bar.setText(L10n.t(context, "Join channel"));
            bar.setGravity(Gravity.CENTER);
            bar.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15);
            bar.setAllCaps(true);
            bar.setTextColor(0xFF3D8FD8);
            bar.setBackgroundColor(LyricsPanel.backgroundOf(root));
            bar.setElevation(dp(context, 4));
            bar.setOnClickListener(view -> join.run());
            ((FrameLayout) root).addView(bar, new FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, dp(context, 51), Gravity.BOTTOM));
        }

        @Override public void dropBar(View root) {
            View bar = root.findViewWithTag(BAR_TAG);
            if (bar != null && bar.getParent() instanceof ViewGroup) ((ViewGroup) bar.getParent()).removeView(bar);
        }

        @Override public String stored() {
            return prefs().getString("previews", "");
        }

        @Override public void store(String previews) {
            prefs().saveString("previews", previews);
        }

        @Override public void toast(String text) {
            Utils.showToastShort(text);
        }

        private SharedPrefCategory prefs() {
            if (prefs == null) prefs = new SharedPrefCategory("hushtelegram_channel_preview");
            return prefs;
        }

        private interface Answer {
            void answer(@Nullable Object response, @Nullable String code);
        }

        private void send(int account, Object request, int flags, Answer answer) {
            Class<?> delegate = requestDelegate();
            if (delegate == null) throw new IllegalStateException("Telegram's request callback isn't patched in");
            Object callback = Proxy.newProxyInstance(delegate.getClassLoader(), new Class<?>[]{delegate}, (proxy, method, args) -> {
                if (method.getDeclaringClass() == Object.class) {
                    switch (method.getName()) {
                        case "equals": return proxy == args[0];
                        case "hashCode": return System.identityHashCode(proxy);
                        default: return "HushTelegram channel preview";
                    }
                }
                Object response = args != null && args.length > 0 ? args[0] : null;
                Object error = args != null && args.length > 1 ? args[1] : null;
                answer.answer(error == null ? response : null, error == null ? null : errorText(error));
                return null;
            });
            if (!sendRequest(account, request, callback, flags)) throw new IllegalStateException("Telegram's request sender isn't patched in");
        }

        private static Object controller(int account) throws ReflectiveOperationException {
            return HostNames.method(Class.forName(MESSAGES), "getInstance", int.class).invoke(null, account);
        }

        private static void processUpdates(int account, Object updates) throws ReflectiveOperationException {
            Object controller = controller(account);
            HostNames.method(controller.getClass(), "processUpdates", Class.forName(TLRPC + "Updates"), boolean.class)
                    .invoke(controller, updates, false);
        }

        /** The first chat in [updates]: its id and access hash, or null. */
        @Nullable
        private static long[] firstChat(Object updates) throws ReflectiveOperationException {
            Object chats = HostNames.field(updates.getClass(), "chats").get(updates);
            if (!(chats instanceof List) || ((List<?>) chats).isEmpty()) return null;
            Object chat = ((List<?>) chats).get(0);

            return new long[]{HostNames.field(chat.getClass(), "id").getLong(chat), HostNames.field(chat.getClass(), "access_hash").getLong(chat)};
        }

        @Nullable
        private static String errorText(Object error) {
            try {
                Object text = HostNames.field(error.getClass(), "text").get(error);
                return text instanceof String ? (String) text : null;
            } catch (ReflectiveOperationException | RuntimeException failure) {
                return null;
            }
        }

        private static boolean flag(Object invite, String name) throws ReflectiveOperationException {
            return HostNames.field(invite.getClass(), name).getBoolean(invite);
        }

        /** [name] on [owner]'s class or the first superclass that declares it. */
        private static Field inherited(Object owner, String name) throws NoSuchFieldException {
            for (Class<?> type = owner.getClass(); type != null; type = type.getSuperclass()) {
                try {
                    Field field = HostNames.declaredField(type, name);
                    field.setAccessible(true);
                    return field;
                } catch (NoSuchFieldException notHere) {
                    // Climb to BaseFragment, which holds it.
                }
            }
            throw new NoSuchFieldException(name);
        }

        private static int dp(Context context, int value) {
            return Math.round(value * context.getResources().getDisplayMetrics().density);
        }
    }

    // Stubs. The patch gives each one Telegram's code; until then they do nothing.

    /** {@code org.telegram.tgnet.RequestDelegate}. */
    @Nullable
    public static Class<?> requestDelegate() { return null; }

    /** {@code ConnectionsManager.getInstance(account).sendRequest(request, callback, flags)}, true once it's sent. */
    public static boolean sendRequest(int account, Object request, Object callback, int flags) { return false; }
}
