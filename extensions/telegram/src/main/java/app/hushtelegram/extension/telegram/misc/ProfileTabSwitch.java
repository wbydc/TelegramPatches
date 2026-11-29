/*
 * Copyright 2026 HushTelegram contributors
 * https://github.com/SysAdminDoc/HushTelegram
 */
package app.hushtelegram.extension.telegram.misc;

import android.os.SystemClock;
import android.view.HapticFeedbackConstants;
import android.view.View;
import android.view.ViewConfiguration;

import java.lang.ref.WeakReference;
import java.util.Collections;
import java.util.Set;

import app.hushtelegram.extension.shared.L10n;
import app.hushtelegram.extension.shared.Utils;
import app.hushtelegram.extension.shared.diagnostics.HookStatus;
import app.hushtelegram.extension.telegram.settings.FamilyNames;
import app.hushtelegram.extension.telegram.settings.Settings;

/**
 * A double tap on the Profile tab of the main screen's bar switches to the next signed-in account,
 * skipping the ones Hide accounts hides while it's on, and the new account opens on the tab the
 * first tap left. Single taps run Telegram's code at once; the second tap is told apart after the
 * fact and takes the place of Telegram's own second tap on Profile. Off by default.
 */
public final class ProfileTabSwitch {
    private ProfileTabSwitch() {}

    /** How long a switch may take to bring up the new main screen before the tab to return to is dropped. */
    static final long RETURN_WITHIN_MS = 5000;

    /** What this needs from Telegram. A test answers it itself. */
    interface Telegram {
        /** The account the app is showing. */
        int selected();

        /** The user id of each account slot, 0 where nobody is signed in. */
        long[] users();

        /** The user ids Hide accounts hides, empty while it's off. */
        Set<Long> hidden();

        /** The page the main screen shows, or -1. */
        int page(Object screen);

        /** The main screen's Profile tab view, or null before its bar is built. */
        Object profileTab(Object screen);

        /** Telegram's own switch to [slot], as a row of the account switcher makes it. False when it can't. */
        boolean switchTo(int slot);

        /** Turns the main screen to [page] without animation and marks its tab. */
        void select(Object screen, int page);

        long now();

        long doubleTapMs();

        void post(Runnable task);
    }

    static Telegram telegram = new Stubs();

    private static WeakReference<Object> lastScreen = new WeakReference<>(null);
    private static long lastTapAt;
    private static int pageBeforeTap = -1;
    private static int returnTo = -1;
    private static long returnBy;

    /** Forgets the taps and the tab to return to. */
    static void reset() {
        lastScreen = new WeakReference<>(null);
        lastTapAt = 0;
        pageBeforeTap = -1;
        returnTo = -1;
        returnBy = 0;
    }

    static boolean active() {
        HookStatus.invoked(FamilyNames.PROFILE_TAB_SWITCH);
        try {
            return Utils.settingsReady() && Settings.PROFILE_TAB_SWITCH.get();
        } catch (Throwable failure) {
            HookStatus.threw(FamilyNames.PROFILE_TAB_SWITCH, "switch", failure);
            return false;
        }
    }

    /**
     * Asked first when a tab of the main screen's bar is tapped, before Telegram turns the page.
     *
     * @return true when the tap was the second of a double tap on Profile, which this took
     */
    public static boolean tabTapped(Object screen, View tab, int position) {
        try {
            if (screen == null || tab == null || !active()) return false;
            if (tab != telegram.profileTab(screen)) {
                lastTapAt = 0;
                return false;
            }
            long now = telegram.now();
            boolean second = lastTapAt != 0 && lastScreen.get() == screen && now - lastTapAt <= telegram.doubleTapMs();
            if (!second) {
                lastTapAt = now;
                lastScreen = new WeakReference<>(screen);
                pageBeforeTap = telegram.page(screen);
                return false;
            }
            lastTapAt = 0;
            switchFrom(tab);

            return true;
        } catch (Throwable failure) {
            HookStatus.threw(FamilyNames.PROFILE_TAB_SWITCH, "tab tap", failure);
            return false;
        }
    }

    private static void switchFrom(View tab) {
        int slot = next(telegram.selected(), telegram.users(), telegram.hidden());
        if (slot < 0) {
            Utils.showToastShort(L10n.t(tab.getContext(), "No other account to switch to."));
            HookStatus.counted(FamilyNames.PROFILE_TAB_SWITCH, "no other account");
            return;
        }
        returnTo = pageBeforeTap;
        returnBy = telegram.now() + RETURN_WITHIN_MS;
        tab.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP);
        if (telegram.switchTo(slot)) {
            HookStatus.counted(FamilyNames.PROFILE_TAB_SWITCH, "account switched");
        } else {
            returnTo = -1;
        }
    }

    /** Called as a main screen finishes building its view: the one a switch just made turns to the tab the first tap left. */
    public static void screenBuilt(Object screen) {
        try {
            int page = returnTo;
            returnTo = -1;
            if (screen == null || page < 0 || telegram.now() > returnBy) return;
            // After the build, so the pager has its pages when it's turned.
            telegram.post(() -> {
                try {
                    telegram.select(screen, page);
                } catch (Throwable failure) {
                    HookStatus.threw(FamilyNames.PROFILE_TAB_SWITCH, "tab after switch", failure);
                }
            });
        } catch (Throwable failure) {
            HookStatus.threw(FamilyNames.PROFILE_TAB_SWITCH, "tab after switch", failure);
        }
    }

    /**
     * The slot after [current], in slot order and coming round, that someone is signed in to and
     * that isn't [hidden]; -1 when there's none.
     */
    static int next(int current, long[] users, Set<Long> hidden) {
        for (int step = 1; step <= users.length; step++) {
            int slot = Math.floorMod(current + step, users.length);
            if (slot != current && users[slot] != 0 && !hidden.contains(users[slot])) return slot;
        }

        return -1;
    }

    private static final class Stubs implements Telegram {
        @Override public int selected() { return Accounts.selected(); }

        @Override public long[] users() { return Accounts.users(); }

        @Override public Set<Long> hidden() {
            return HiddenAccounts.available() ? HiddenAccounts.hidden() : Collections.emptySet();
        }

        @Override public int page(Object screen) { return ProfileTabSwitch.page(screen); }

        @Override public Object profileTab(Object screen) { return ProfileTabSwitch.profileTab(screen); }

        @Override public boolean switchTo(int slot) { return ProfileTabSwitch.switchTo(slot); }

        @Override public void select(Object screen, int page) { ProfileTabSwitch.select(screen, page); }

        @Override public long now() { return SystemClock.uptimeMillis(); }

        @Override public long doubleTapMs() { return ViewConfiguration.getDoubleTapTimeout(); }

        @Override public void post(Runnable task) { Utils.runOnMainThread(task); }
    }

    // Stubs. The patch gives each one Telegram's code; until then they do nothing.

    /** The main screen's pager's page showing now, or -1. */
    public static int page(Object screen) { return -1; }

    /** The last of the main screen's tab views, its Profile tab. */
    public static Object profileTab(Object screen) { return null; }

    /** {@code LaunchActivity.<instance>.<switch>(slot)}, when the instance is there. */
    public static boolean switchTo(int slot) { return false; }

    /** The pager's plain page setter, then the screen's mark on the tab. */
    public static void select(Object screen, int page) {}
}
