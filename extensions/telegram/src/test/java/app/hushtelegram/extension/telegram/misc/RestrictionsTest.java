/*
 * Copyright 2026 HushTelegram contributors
 * https://github.com/SysAdminDoc/HushTelegram
 */
package app.hushtelegram.extension.telegram.misc;

import static org.junit.Assert.*;

import app.hushtelegram.extension.shared.SettingsContextRule;
import app.hushtelegram.extension.shared.diagnostics.HookStatus;
import app.hushtelegram.extension.shared.settings.HushTelegramPause;
import app.hushtelegram.extension.shared.settings.PauseForTests;
import app.hushtelegram.extension.shared.settings.SettingReadsForTests;
import app.hushtelegram.extension.telegram.settings.FamilyNames;
import app.hushtelegram.extension.telegram.settings.Settings;
import org.junit.After;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 30)
public class RestrictionsTest {
    @Rule public final SettingsContextRule settingsContext = new SettingsContextRule();

    @Before public void reset() { restore(); }
    @After public void restore() {
        PauseForTests.resume();
        SettingReadsForTests.mend(Settings.SHOW_RESTRICTED);
        Settings.SHOW_RESTRICTED.resetToDefault();
        HookStatus.clear();
    }

    @Test public void offByDefaultTelegramKeepsItsRestrictions() {
        assertFalse(Settings.SHOW_RESTRICTED.get());
        assertFalse(Restrictions.ignore());
        assertTrue(String.join("\n", HookStatus.report()).contains(FamilyNames.SHOW_RESTRICTED));
    }

    @Test public void onNoRestrictionIsShown() {
        Settings.SHOW_RESTRICTED.save(true);
        assertTrue(Restrictions.ignore());
    }

    @Test public void pausingAnEarlyStartOrAnUnreadableSwitchLeavesRestrictionsToTelegram() {
        Settings.SHOW_RESTRICTED.save(true);
        for (HushTelegramPause.Reason reason : HushTelegramPause.Reason.values()) {
            if (reason == HushTelegramPause.Reason.NONE) continue;
            PauseForTests.pause(reason);
            assertFalse(reason.name(), Restrictions.ignore());
            PauseForTests.resume();
        }
        SettingsContextRule.withoutContext(() -> assertFalse(Restrictions.ignore()));
        SettingReadsForTests.breakReads(Settings.SHOW_RESTRICTED);
        assertFalse(Restrictions.ignore());
        assertFalse(HookStatus.missing(FamilyNames.SHOW_RESTRICTED).isEmpty());
    }
}
