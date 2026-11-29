/*
 * Copyright 2026 HushTelegram contributors
 * https://github.com/SysAdminDoc/HushTelegram
 */
package app.hushtelegram.extension.telegram.misc;

/** Asks {@link ChannelPreview} whether it would act, since the unpatched app has no invite to offer. */
public final class ChannelPreviewForTests {
    private ChannelPreviewForTests() {}

    public static boolean active() {
        return ChannelPreview.active();
    }
}
