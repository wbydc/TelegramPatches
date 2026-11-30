/*
 * Copyright 2026 HushTelegram contributors
 * https://github.com/SysAdminDoc/HushTelegram
 */
package app.hushtelegram.extension.telegram.settings;

import androidx.annotation.Nullable;

/**
 * Telegram's theme colors, by the key names its theme files use (windowBackgroundWhite and the
 * like). The settings patch fills both stubs with Telegram's own key lookup and getColor; left
 * unfilled, or on a key the build doesn't know, every color answers null.
 */
public final class TelegramTheme {
    private TelegramTheme() {}

    /** The color Telegram's current theme gives [key], or null when it can't be read. */
    @Nullable
    public static Integer color(String key) {
        try {
            int id = keyId(key);

            return id < 0 ? null : colorById(id);
        } catch (Throwable unreadable) {
            return null;
        }
    }

    // Stubs. The patch gives each one Telegram's code; until then they answer nothing.

    /** Telegram's color id for a theme file key, or -1. */
    public static int keyId(String key) { return -1; }

    /** The color the current theme gives a color id. */
    public static int colorById(int id) { return 0; }
}
