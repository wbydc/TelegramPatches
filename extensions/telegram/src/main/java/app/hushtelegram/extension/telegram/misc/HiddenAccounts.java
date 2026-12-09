/*
 * Copyright 2026 HushTelegram contributors
 * https://github.com/SysAdminDoc/HushTelegram
 */
package app.hushtelegram.extension.telegram.misc;

import android.app.Activity;
import android.content.Context;
import android.content.ContextWrapper;
import android.content.SharedPreferences;
import android.view.HapticFeedbackConstants;
import android.view.MotionEvent;
import android.view.View;
import android.widget.PopupWindow;

import java.lang.ref.WeakReference;
import java.lang.reflect.Field;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.function.Function;

import app.hushtelegram.extension.shared.L10n;
import app.hushtelegram.extension.shared.Utils;
import app.hushtelegram.extension.shared.diagnostics.HookStatus;
import app.hushtelegram.extension.telegram.settings.FamilyNames;
import app.hushtelegram.extension.telegram.settings.PasscodePrompt;
import app.hushtelegram.extension.telegram.settings.PatchFamily;
import app.hushtelegram.extension.telegram.settings.Settings;

/**
 * Accounts kept out of Telegram's account lists (the switcher on the main screen and the one in
 * Settings). This only changes what those lists show. A hidden account stays signed in, keeps
 * syncing and keeps its notifications as Telegram's own settings have them. Nothing is signed out
 * or deleted. The account you are using always shows, and so does at least one other when the
 * picks would leave none.
 */
public final class HiddenAccounts {
    private HiddenAccounts() {}

    /** What the diagnostic report counts each account an account list left out as. */
    static final String LEFT_OUT = "account left out of an account list";

    static final String PREFS = "hushtelegram_hidden_accounts";
    private static final String KEY = "users";

    static Function<Context, SharedPreferences> store = context -> context.getSharedPreferences(PREFS, Context.MODE_PRIVATE);

    /** Telegram's side, through the stubs below. A test answers it itself. */
    static Telegram telegram = new Stubs();

    /** A signed-in account the settings page lists. */
    public static final class Account {
        public final int slot;
        public final long user;
        public final String name;

        Account(int slot, long user, String name) {
            this.slot = slot;
            this.user = user;
            this.name = name;
        }
    }

    /** Whether the hiding is on in this build and in the settings. */
    public static boolean available() {
        try {
            return Utils.settingsReady() && Settings.HIDE_ACCOUNTS.get() && PatchFamily.Capability.HIDDEN_ACCOUNTS.installed();
        } catch (Throwable failure) {
            HookStatus.threw(FamilyNames.HIDE_FOLDER_COUNTERS, "hidden accounts", failure);
            return false;
        }
    }

    /**
     * Stands in for {@code UserConfig.isClientActivated()} in Telegram's account lists: the same
     * answer, except a hidden account that isn't the one in use says it isn't signed in.
     */
    public static boolean activated(Object config) {
        boolean real = telegram.activated(config);
        try {
            if (!real) return false;
            // One the duress passcode hides stays out whatever the switch says, and isn't counted (#136).
            if (DecoyAccounts.on() && DecoyAccounts.hides(telegram.userOf(config))) return false;
            if (!available()) return true;
            long user = telegram.userOf(config);
            if (user == 0 || !hidden().contains(user)) return real;
            // Swiped into view in the switcher that's open now.
            if (revealed) return real;
            // The account in use stays in its own lists, so the list never shows the wrong "you".
            if (user == telegram.userId(telegram.selectedAccount())) return real;
            HookStatus.counted(FamilyNames.HIDE_FOLDER_COUNTERS, LEFT_OUT);
            return false;
        } catch (Throwable failure) {
            HookStatus.threw(FamilyNames.HIDE_FOLDER_COUNTERS, "hidden accounts", failure);
            return real;
        }
    }

    // The account switcher (long press on the Profile tab). Swiping up on its rows shows the hidden
    // accounts until the switcher closes, and a long press on a row hides or shows that account.

    /** Whether the hidden accounts show in the switcher that's open now. */
    static volatile boolean revealed;
    /** Counts the switcher's openings, so closing an older one can't hide what a newer one shows. */
    private static int session;
    private static boolean reopening;
    private static WeakReference<Object> switcherHost = new WeakReference<>(null);
    private static WeakReference<View> switcherAnchor = new WeakReference<>(null);

    /** Called as the switcher starts building its rows. A fresh opening starts with the hidden accounts hidden. */
    public static void switcherOpened(Object host, View anchor) {
        try {
            if (reopening) {
                reopening = false;
            } else {
                revealed = false;
            }
            session++;
            switcherHost = new WeakReference<>(host);
            switcherAnchor = new WeakReference<>(anchor);
        } catch (Throwable failure) {
            HookStatus.threw(FamilyNames.HIDE_FOLDER_COUNTERS, "account switcher", failure);
        }
    }

    /** Called for each account row of the switcher, once its tap action is set. [options] is the open menu. */
    public static void switcherRow(View row, int slot, Object options) {
        try {
            if (!available()) return;
            long user = telegram.userId(slot);
            if (user == 0) return;
            if (hidden().contains(user)) row.setAlpha(0.5f);
            int opened = session;
            row.addOnAttachStateChangeListener(new View.OnAttachStateChangeListener() {
                @Override public void onViewAttachedToWindow(View view) {}

                @Override public void onViewDetachedFromWindow(View view) {
                    // The switcher closed. Hide them again unless a newer one is already open.
                    if (opened == session && !reopening) revealed = false;
                }
            });
            row.setOnLongClickListener(view -> {
                toggle(slot, options, view);
                return true;
            });
            float threshold = 48 * row.getResources().getDisplayMetrics().density;
            float[] start = {Float.NaN};
            row.setOnTouchListener((view, event) -> {
                switch (event.getActionMasked()) {
                    case MotionEvent.ACTION_DOWN:
                        start[0] = event.getRawY();
                        break;
                    case MotionEvent.ACTION_MOVE:
                        if (!Float.isNaN(start[0]) && start[0] - event.getRawY() > threshold) {
                            start[0] = Float.NaN;
                            if (!revealed && hidesAny()) reveal(options, view);
                        }
                        break;
                    default:
                        break;
                }
                return false;
            });
        } catch (Throwable failure) {
            HookStatus.threw(FamilyNames.HIDE_FOLDER_COUNTERS, "account switcher", failure);
        }
    }

    /** Whether any signed-in account other than the one in use is hidden, so a swipe has something to show. */
    private static boolean hidesAny() {
        Set<Long> hide = hidden();
        long current = telegram.userId(telegram.selectedAccount());
        List<Account> all = accounts();
        if (all == null) return false;
        for (Account account : all) {
            if (account.user != current && hide.contains(account.user)) return true;
        }
        return false;
    }

    private static void reveal(Object options, View row) {
        row.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS);
        if (Settings.HIDDEN_ACCOUNTS_LOCK.get() && AppPasscode.isSet()) {
            Activity activity = activityOf(row);
            if (activity == null) return;
            dismiss(options);
            PasscodePrompt.ask(activity, L10n.t("Passcode needed"), () -> {
                revealed = true;
                reopen();
            });
            return;
        }
        revealed = true;
        refresh(options);
    }

    private static void toggle(int slot, Object options, View row) {
        long user = telegram.userId(slot);
        List<Account> all = accounts();
        if (user == 0 || all == null) return;
        Set<Long> hide = new HashSet<>(hidden());
        boolean hiding = hide.add(user);
        if (!hiding) hide.remove(user);
        if (hiding && !leavesOne(all, hide)) {
            Utils.showToastShort(L10n.t("At least one account has to stay shown."));
            return;
        }
        String name = null;
        for (Account account : all) {
            if (account.user == user) name = account.name;
        }
        row.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS);
        if (!hide(hide)) return;
        Utils.showToastShort(hiding ? L10n.f("%1$s is hidden.", name) : L10n.f("%1$s shows again.", name));
        refresh(options);
    }

    /** Builds the switcher again, so its rows follow what just changed. */
    private static void refresh(Object options) {
        // The old rows may detach right away, and that mustn't hide what's being shown.
        reopening = true;
        try {
            dismiss(options);
        } finally {
            reopening = false;
        }
        reopen();
    }

    private static void reopen() {
        Object host = switcherHost.get();
        View anchor = switcherAnchor.get();
        if (host == null || anchor == null || !anchor.isAttachedToWindow()) return;
        reopening = true;
        try {
            reopenSwitcher(host, anchor);
        } finally {
            reopening = false;
        }
    }

    /** Closes Telegram's menu through the popup window it holds, which runs its own closing steps too. */
    private static void dismiss(Object options) {
        for (Class<?> type = options.getClass(); type != null && type != Object.class; type = type.getSuperclass()) {
            for (Field field : type.getDeclaredFields()) {
                if (!PopupWindow.class.isAssignableFrom(field.getType())) continue;
                try {
                    field.setAccessible(true);
                    Object popup = field.get(options);
                    if (popup != null) {
                        ((PopupWindow) popup).dismiss();
                        return;
                    }
                } catch (ReflectiveOperationException | RuntimeException failure) {
                    HookStatus.threw(FamilyNames.HIDE_FOLDER_COUNTERS, "account switcher", failure);
                }
            }
        }
    }

    private static Activity activityOf(View view) {
        Context context = view.getContext();
        while (context instanceof ContextWrapper) {
            if (context instanceof Activity) return (Activity) context;
            context = ((ContextWrapper) context).getBaseContext();
        }
        return Utils.getActivity();
    }

    /**
     * Stands in for {@code UserConfig.isClientActivated()} where Telegram decides whether to show an
     * account's notification. A no makes Telegram clear that account's notification instead, so a
     * hidden account that isn't the one in use stays quiet while Mute hidden accounts is on.
     */
    public static boolean notifies(Object config) {
        boolean real = telegram.activated(config);
        try {
            if (!real || !available() || !Settings.HIDDEN_ACCOUNTS_MUTE.get()) return real;
            long user = telegram.userOf(config);
            if (user == 0 || !hidden().contains(user)) return real;
            if (user == telegram.userId(telegram.selectedAccount())) return real;
            HookStatus.counted(FamilyNames.HIDE_FOLDER_COUNTERS, MUTED);
            return false;
        } catch (Throwable failure) {
            HookStatus.threw(FamilyNames.HIDE_FOLDER_COUNTERS, "hidden accounts", failure);
            return real;
        }
    }

    /** What the diagnostic report counts each notification of a hidden account it kept quiet as. */
    static final String MUTED = "notification of a hidden account kept quiet";

    /** The user ids picked to hide, across every account on this phone. */
    public static Set<Long> hidden() {
        Context context = Utils.getContext();
        if (context == null) return Collections.emptySet();
        Set<String> saved = store.apply(context).getStringSet(KEY, null);
        if (saved == null) return Collections.emptySet();
        Set<Long> ids = new HashSet<>();
        for (String id : saved) {
            try {
                ids.add(Long.parseLong(id));
            } catch (NumberFormatException skipped) {
                // Not one of ours.
            }
        }
        return Collections.unmodifiableSet(ids);
    }

    /** The signed-in accounts, in Telegram's order, or null when Telegram can't be read. */
    public static List<Account> accounts() {
        try {
            List<Account> list = new ArrayList<>();
            for (int slot = 0; slot < telegram.accountSlots(); slot++) {
                long user = telegram.userId(slot);
                if (user == 0 || DecoyAccounts.hides(user)) continue;
                String name = telegram.peerName(slot, user);
                list.add(new Account(slot, user, name == null || name.isEmpty()
                        ? L10n.f("Account %1$s", String.valueOf(slot + 1)) : name));
            }
            return list;
        } catch (Throwable failure) {
            HookStatus.threw(FamilyNames.HIDE_FOLDER_COUNTERS, "hidden accounts", failure);
            return null;
        }
    }

    /** Whether picking [hide] from [all] would leave at least one account showing. */
    public static boolean leavesOne(List<Account> all, Set<Long> hide) {
        for (Account account : all) {
            if (!hide.contains(account.user)) return true;
        }
        return false;
    }

    /**
     * Saves [ids] as the hidden accounts, none for an empty set. It's written before this returns,
     * so call it off the main thread. An account the duress passcode hides wasn't in the list to
     * tick, so one picked before stays picked.
     *
     * @return whether it was written
     */
    public static boolean hide(Set<Long> ids) {
        Context context = Utils.getContext();
        if (context == null) return false;
        SharedPreferences.Editor edit = store.apply(context).edit();
        Set<String> saved = new LinkedHashSet<>();
        for (long id : ids) saved.add(String.valueOf(id));
        for (long id : hidden()) if (DecoyAccounts.hides(id)) saved.add(String.valueOf(id));
        if (saved.isEmpty()) edit.remove(KEY);
        else edit.putStringSet(KEY, saved);
        return edit.commit();
    }

    /** What the settings row says: the names of the hidden accounts signed in now, or that there are none. */
    public static String summary(List<Account> all) {
        Set<Long> hidden = hidden();
        List<String> names = new ArrayList<>();
        if (all != null) {
            for (Account account : all) {
                if (hidden.contains(account.user)) names.add(account.name);
            }
        }
        return names.isEmpty() ? L10n.t("No accounts hidden yet.") : String.join(", ", names);
    }

    /** What this needs from Telegram. */
    interface Telegram {
        boolean activated(Object config);

        long userOf(Object config);

        int selectedAccount();

        int accountSlots();

        long userId(int account);

        String peerName(int account, long id);
    }

    private static final class Stubs implements Telegram {
        @Override public boolean activated(Object config) { return HiddenAccounts.isActive(config); }

        @Override public long userOf(Object config) { return HiddenAccounts.userIdOf(config); }

        @Override public int selectedAccount() { return HiddenChats.telegram.selectedAccount(); }

        @Override public int accountSlots() { return HiddenChats.telegram.accountSlots(); }

        @Override public long userId(int account) { return HiddenChats.telegram.userId(account); }

        @Override public String peerName(int account, long id) { return HiddenChats.telegram.peerName(account, id); }
    }

    // Stubs. The patch gives each one Telegram's code; until then they do nothing.

    /** {@code config.isClientActivated()}, the answer the account lists asked for before. */
    public static boolean isActive(Object config) { return false; }

    /** {@code config.getClientUserId()}. */
    public static long userIdOf(Object config) { return 0; }

    /** {@code host.<the switcher>(anchor)}: opens the account switcher again, as a long press on the Profile tab does. */
    public static void reopenSwitcher(Object host, View anchor) {}
}
