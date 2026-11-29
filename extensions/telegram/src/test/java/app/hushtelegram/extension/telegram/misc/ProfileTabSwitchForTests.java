/*
 * Copyright 2026 HushTelegram contributors
 * https://github.com/SysAdminDoc/HushTelegram
 */
package app.hushtelegram.extension.telegram.misc;

/** Asks {@link ProfileTabSwitch} whether it would act, since the unpatched app has no Profile tab to compare with. */
public final class ProfileTabSwitchForTests {
    private ProfileTabSwitchForTests() {}

    public static boolean active() {
        return ProfileTabSwitch.active();
    }
}
