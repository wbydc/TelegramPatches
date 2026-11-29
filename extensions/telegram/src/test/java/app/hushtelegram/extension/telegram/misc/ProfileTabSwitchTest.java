/*
 * Copyright 2026 HushTelegram contributors
 * https://github.com/SysAdminDoc/HushTelegram
 */
package app.hushtelegram.extension.telegram.misc;

import static org.junit.Assert.*;

import android.view.View;

import app.hushtelegram.extension.shared.SettingsContextRule;
import app.hushtelegram.extension.shared.diagnostics.HookStatus;
import app.hushtelegram.extension.shared.settings.SettingReadsForTests;
import app.hushtelegram.extension.telegram.settings.FamilyNames;
import app.hushtelegram.extension.telegram.settings.Settings;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import org.junit.After;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import org.robolectric.shadows.ShadowToast;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 30)
public class ProfileTabSwitchTest {
    private static final long DOUBLE_TAP_MS = 300;
    private static final int CHATS = 0;
    private static final int PROFILE = 3;

    @Rule public final SettingsContextRule settingsContext = new SettingsContextRule();

    private final Object screen = new Object();
    private View profile;
    private View chats;
    private Fake fake;
    private ProfileTabSwitch.Telegram stock;

    /** Telegram as the gesture sees it: slot 0 (user 10) in use, 1 empty, 2 (user 30) and 3 (user 40) signed in. */
    private static final class Fake implements ProfileTabSwitch.Telegram {
        int selected = 0;
        long[] users = {10, 0, 30, 40};
        Set<Long> hidden = new HashSet<>();
        int page = CHATS;
        Object tab;
        long now = 1_000_000;
        boolean switches = true;
        final List<Integer> switched = new ArrayList<>();
        final List<String> selects = new ArrayList<>();

        @Override public int selected() { return selected; }
        @Override public long[] users() { return users; }
        @Override public Set<Long> hidden() { return hidden; }
        @Override public int page(Object screen) { return page; }
        @Override public Object profileTab(Object screen) { return tab; }
        @Override public boolean switchTo(int slot) { switched.add(slot); return switches; }
        @Override public void select(Object screen, int page) { selects.add(screen + "@" + page); }
        @Override public long now() { return now; }
        @Override public long doubleTapMs() { return DOUBLE_TAP_MS; }
        @Override public void post(Runnable task) { task.run(); }
    }

    @Before public void setUp() {
        profile = new View(RuntimeEnvironment.getApplication());
        chats = new View(RuntimeEnvironment.getApplication());
        stock = ProfileTabSwitch.telegram;
        fake = new Fake();
        fake.tab = profile;
        ProfileTabSwitch.telegram = fake;
        ProfileTabSwitch.reset();
        Settings.PROFILE_TAB_SWITCH.save(true);
    }

    @After public void tearDown() {
        ProfileTabSwitch.telegram = stock;
        ProfileTabSwitch.reset();
        SettingReadsForTests.mend(Settings.PROFILE_TAB_SWITCH);
        Settings.PROFILE_TAB_SWITCH.resetToDefault();
        HookStatus.clear();
        ShadowToast.reset();
    }

    /** Two taps on Profile [gapMs] apart; the answers to both. */
    private List<Boolean> doubleTap(long gapMs) {
        boolean first = ProfileTabSwitch.tabTapped(screen, profile, PROFILE);
        fake.page = PROFILE;
        fake.now += gapMs;
        boolean second = ProfileTabSwitch.tabTapped(screen, profile, PROFILE);

        return Arrays.asList(first, second);
    }

    @Test public void nextComesRoundPastEmptySlots() {
        int fromLast = ProfileTabSwitch.next(3, new long[] {10, 0, 30, 40}, Collections.emptySet());
        int fromFirst = ProfileTabSwitch.next(0, new long[] {10, 0, 30, 40}, Collections.emptySet());

        assertEquals(0, fromLast);
        assertEquals(2, fromFirst);
    }

    @Test public void nextSkipsHiddenAccounts() {
        int next = ProfileTabSwitch.next(0, new long[] {10, 0, 30, 40}, new HashSet<>(Collections.singletonList(30L)));

        assertEquals(3, next);
    }

    @Test public void nextFromAHiddenAccountInUseGoesToTheNextShownOne() {
        int next = ProfileTabSwitch.next(2, new long[] {10, 0, 30, 40}, new HashSet<>(Arrays.asList(30L, 40L)));

        assertEquals(0, next);
    }

    @Test public void nextIsNoneWhenEveryOtherAccountIsHiddenOrEmpty() {
        int hidden = ProfileTabSwitch.next(0, new long[] {10, 0, 30}, new HashSet<>(Collections.singletonList(30L)));
        int alone = ProfileTabSwitch.next(0, new long[] {10, 0, 0, 0}, Collections.emptySet());
        int unreadable = ProfileTabSwitch.next(0, new long[0], Collections.emptySet());

        assertEquals(-1, hidden);
        assertEquals(-1, alone);
        assertEquals(-1, unreadable);
    }

    @Test public void offByDefaultEveryTapStaysTelegrams() {
        Settings.PROFILE_TAB_SWITCH.resetToDefault();

        List<Boolean> taken = doubleTap(100);

        assertFalse(Settings.PROFILE_TAB_SWITCH.get());
        assertEquals(Arrays.asList(false, false), taken);
        assertEquals(Collections.emptyList(), fake.switched);
        assertTrue(String.join("\n", HookStatus.report()).contains(FamilyNames.PROFILE_TAB_SWITCH));
    }

    @Test public void aDoubleTapOnProfileSwitchesToTheNextAccount() {
        List<Boolean> taken = doubleTap(100);

        assertEquals("the first tap stays Telegram's, the second is taken", Arrays.asList(false, true), taken);
        assertEquals(Collections.singletonList(2), fake.switched);
    }

    @Test public void theNewMainScreenTurnsToTheTabTheFirstTapLeft() {
        Object rebuilt = new Object();
        doubleTap(100);

        ProfileTabSwitch.screenBuilt(rebuilt);
        ProfileTabSwitch.screenBuilt(new Object());

        assertEquals("only the screen the switch made", Collections.singletonList(rebuilt + "@" + CHATS), fake.selects);
    }

    @Test public void aDoubleTapFromProfileComesBackToProfile() {
        fake.page = PROFILE;
        Object rebuilt = new Object();
        doubleTap(100);

        ProfileTabSwitch.screenBuilt(rebuilt);

        assertEquals(Collections.singletonList(rebuilt + "@" + PROFILE), fake.selects);
    }

    @Test public void aScreenBuiltLongAfterTheSwitchIsLeftAlone() {
        doubleTap(100);
        fake.now += ProfileTabSwitch.RETURN_WITHIN_MS + 1;

        ProfileTabSwitch.screenBuilt(new Object());

        assertEquals(Collections.emptyList(), fake.selects);
    }

    @Test public void aSwitchTelegramCantMakeReturnsToNoTab() {
        fake.switches = false;
        doubleTap(100);

        ProfileTabSwitch.screenBuilt(new Object());

        assertEquals(Collections.emptyList(), fake.selects);
    }

    @Test public void hiddenAccountsAreSkipped() {
        fake.hidden.add(30L);

        doubleTap(100);

        assertEquals(Collections.singletonList(3), fake.switched);
    }

    @Test public void withNoOtherAccountTheTapIsTakenAndAToastSaysSo() {
        fake.users = new long[] {10, 0, 0, 0};

        List<Boolean> taken = doubleTap(100);

        assertEquals(Arrays.asList(false, true), taken);
        assertEquals(Collections.emptyList(), fake.switched);
        assertEquals("No other account to switch to.", ShadowToast.getTextOfLatestToast());
    }

    @Test public void tapsFurtherApartThanADoubleTapSwitchNothing() {
        List<Boolean> taken = doubleTap(DOUBLE_TAP_MS + 1);

        assertEquals(Arrays.asList(false, false), taken);
        assertEquals(Collections.emptyList(), fake.switched);
    }

    @Test public void anotherTabBetweenTheTapsSwitchesNothing() {
        ProfileTabSwitch.tabTapped(screen, profile, PROFILE);
        fake.now += 50;
        boolean other = ProfileTabSwitch.tabTapped(screen, chats, CHATS);
        fake.now += 50;
        boolean last = ProfileTabSwitch.tabTapped(screen, profile, PROFILE);

        assertFalse(other);
        assertFalse(last);
        assertEquals(Collections.emptyList(), fake.switched);
    }

    @Test public void aThirdQuickTapStartsOverRatherThanSwitchingAgain() {
        doubleTap(100);
        fake.now += 100;

        boolean third = ProfileTabSwitch.tabTapped(screen, profile, PROFILE);

        assertFalse(third);
        assertEquals(Collections.singletonList(2), fake.switched);
    }

    @Test public void aSwitchThatCantBeReadLeavesTheTapToTelegram() {
        SettingReadsForTests.breakReads(Settings.PROFILE_TAB_SWITCH);

        List<Boolean> taken = doubleTap(100);

        assertEquals(Arrays.asList(false, false), taken);
        assertFalse(HookStatus.missing(FamilyNames.PROFILE_TAB_SWITCH).isEmpty());
    }
}
