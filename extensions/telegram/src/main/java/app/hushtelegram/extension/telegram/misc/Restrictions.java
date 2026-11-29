/*
 * Copyright 2026 HushTelegram contributors
 * https://github.com/SysAdminDoc/HushTelegram
 */
package app.hushtelegram.extension.telegram.misc;

import app.hushtelegram.extension.shared.Utils;
import app.hushtelegram.extension.shared.diagnostics.HookStatus;
import app.hushtelegram.extension.telegram.settings.FamilyNames;
import app.hushtelegram.extension.telegram.settings.Settings;

/**
 * Telegram's server marks some channels, groups, bots and posts as restricted on certain platforms,
 * and the Android app then shows a notice in their place even though the content came down with it.
 * With the switch on, the app finds no restriction that applies, so they open like any other. What
 * the server withholds still never arrives, and the 18+ filter is Telegram's own setting.
 */
public final class Restrictions {
    private Restrictions() {}

    /** Asked before Telegram looks for a restriction. True means there's none to show. */
    public static boolean ignore() {
        HookStatus.invoked(FamilyNames.SHOW_RESTRICTED);
        try {
            return Utils.settingsReady() && Settings.SHOW_RESTRICTED.get();
        } catch (Throwable failure) {
            HookStatus.threw(FamilyNames.SHOW_RESTRICTED, "switch", failure);
            return false;
        }
    }
}
