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
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.junit.After;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.telegram.tgnet.TLRPC;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 30)
public class ChannelPreviewTest {
    private static final int ACCOUNT = 0;
    private static final long CHAT = 777;
    private static final long ACCESS = 4242;
    private static final ChannelPreview.Invite CHANNEL = new ChannelPreview.Invite(true, false, false, false);

    @Rule public final SettingsContextRule settingsContext = new SettingsContextRule();

    private Fake fake;
    private ChannelPreview.Telegram stock;

    /** A chat screen as Telegram's fragment holds it: its account, its chat and its view. */
    private static final class Screen {
        final int account;
        final long chat;
        final View view;

        Screen(int account, long chat) {
            this.account = account;
            this.chat = chat;
            this.view = new View(RuntimeEnvironment.getApplication());
        }
    }

    private static final class Fake implements ChannelPreview.Telegram {
        int selected = ACCOUNT;
        ChannelPreview.Invite invite = CHANNEL;
        String stored = "";
        String refusal;
        final List<String> joins = new ArrayList<>();
        final List<String> opened = new ArrayList<>();
        final List<String> left = new ArrayList<>();
        final List<String> toasts = new ArrayList<>();
        final List<Runnable> posted = new ArrayList<>();
        final Map<View, Runnable> bars = new HashMap<>();

        @Override public int selected() { return selected; }
        @Override public ChannelPreview.Invite read(Object invite) { return this.invite; }

        @Override public void join(int account, String hash, ChannelPreview.Joined answer) {
            joins.add(account + ":" + hash);
            if (refusal != null) answer.failed(refusal);
            else answer.joined(CHAT, ACCESS);
        }

        @Override public void open(String hash) { opened.add(hash); }

        @Override public void leave(ChannelPreview.Preview preview, boolean onScreen) {
            left.add(preview.account + ":" + preview.chat + ":" + preview.accessHash + (onScreen ? " on screen" : " by request"));
        }

        @Override public long chatOf(Object screen) { return ((Screen) screen).chat; }
        @Override public int accountOf(Object screen) { return ((Screen) screen).account; }
        @Override public View viewOf(Object screen) { return ((Screen) screen).view; }
        @Override public void post(Runnable task) { posted.add(task); }
        @Override public void showBar(View root, Runnable join) { bars.put(root, join); }
        @Override public void dropBar(View root) { bars.remove(root); }
        @Override public String stored() { return stored; }
        @Override public void store(String previews) { stored = previews; }
        @Override public void toast(String text) { toasts.add(text); }
    }

    @Before public void setUp() {
        stock = ChannelPreview.telegram;
        fake = new Fake();
        ChannelPreview.telegram = fake;
        ChannelPreview.reset();
        Settings.CHANNEL_PREVIEW.save(true);
    }

    @After public void tearDown() {
        ChannelPreview.telegram = stock;
        ChannelPreview.reset();
        SettingReadsForTests.mend(Settings.CHANNEL_PREVIEW);
        Settings.CHANNEL_PREVIEW.resetToDefault();
        HookStatus.clear();
    }

    private void runPosted() {
        List<Runnable> tasks = new ArrayList<>(fake.posted);
        fake.posted.clear();
        for (Runnable task : tasks) task.run();
    }

    @Test public void offByDefaultTheLinkStaysTelegrams() {
        Settings.CHANNEL_PREVIEW.resetToDefault();

        boolean taken = ChannelPreview.offer(new Object(), "abc", ACCOUNT);

        assertFalse(Settings.CHANNEL_PREVIEW.get());
        assertFalse(taken);
        assertEquals(Collections.emptyList(), fake.joins);
    }

    @Test public void aChannelLinkJoinsQuietlyAndOpensAgain() {
        boolean taken = ChannelPreview.offer(new Object(), "abc", ACCOUNT);

        assertTrue(taken);
        assertEquals(Collections.singletonList("0:abc"), fake.joins);
        assertEquals(Collections.singletonList("abc"), fake.opened);
        assertEquals("0:777:4242", fake.stored);
    }

    @Test public void groupsApprovalLinksAndPaidChannelsKeepTelegramsDialog() {
        List<ChannelPreview.Invite> kept = Arrays.asList(
                new ChannelPreview.Invite(false, false, false, false),
                new ChannelPreview.Invite(true, true, false, false),
                new ChannelPreview.Invite(true, false, true, false),
                new ChannelPreview.Invite(true, false, false, true));
        List<Boolean> taken = new ArrayList<>();

        for (ChannelPreview.Invite invite : kept) {
            fake.invite = invite;
            taken.add(ChannelPreview.offer(new Object(), "abc", ACCOUNT));
        }

        assertEquals(Arrays.asList(false, false, false, false), taken);
        assertEquals(Collections.emptyList(), fake.joins);
    }

    @Test public void anotherAccountsLinkStaysTelegrams() {
        boolean taken = ChannelPreview.offer(new Object(), "abc", ACCOUNT + 1);

        assertFalse(taken);
        assertEquals(Collections.emptyList(), fake.joins);
    }

    @Test public void aRefusedJoinSaysSoAndRemembersNothing() {
        fake.refusal = "CHANNELS_TOO_MUCH";

        boolean taken = ChannelPreview.offer(new Object(), "abc", ACCOUNT);

        assertTrue(taken);
        assertEquals("", fake.stored);
        assertEquals(Collections.emptyList(), fake.opened);
        assertEquals(Collections.singletonList("The channel couldn't be opened for a preview. (CHANNELS_TOO_MUCH)"), fake.toasts);
    }

    @Test public void thePreviewedChannelGetsAJoinBarAndOtherChatsDont() {
        ChannelPreview.offer(new Object(), "abc", ACCOUNT);
        Screen preview = new Screen(ACCOUNT, CHAT);
        Screen other = new Screen(ACCOUNT, CHAT + 1);
        Screen sameIdElsewhere = new Screen(ACCOUNT + 1, CHAT);

        ChannelPreview.chatShown(preview);
        ChannelPreview.chatShown(other);
        ChannelPreview.chatShown(sameIdElsewhere);

        assertEquals(Collections.singleton(preview.view), fake.bars.keySet());
    }

    @Test public void closingThePreviewLeavesTheChannel() {
        ChannelPreview.offer(new Object(), "abc", ACCOUNT);
        Screen preview = new Screen(ACCOUNT, CHAT);
        ChannelPreview.chatShown(preview);

        ChannelPreview.chatClosed(preview);

        assertEquals(Collections.singletonList("0:777:4242 on screen"), fake.left);
        assertEquals("", fake.stored);
    }

    @Test public void onlyTheLastOpenScreenOfTheChannelLeavesIt() {
        ChannelPreview.offer(new Object(), "abc", ACCOUNT);
        Screen first = new Screen(ACCOUNT, CHAT);
        Screen second = new Screen(ACCOUNT, CHAT);
        ChannelPreview.chatShown(first);
        ChannelPreview.chatShown(second);

        ChannelPreview.chatClosed(second);
        List<String> afterOne = new ArrayList<>(fake.left);
        ChannelPreview.chatClosed(first);

        assertEquals(Collections.emptyList(), afterOne);
        assertEquals(Collections.singletonList("0:777:4242 on screen"), fake.left);
    }

    @Test public void joinKeepsTheChannelAndDropsTheBar() {
        ChannelPreview.offer(new Object(), "abc", ACCOUNT);
        Screen preview = new Screen(ACCOUNT, CHAT);
        ChannelPreview.chatShown(preview);

        fake.bars.get(preview.view).run();
        ChannelPreview.chatClosed(preview);

        assertTrue(fake.bars.isEmpty());
        assertEquals(Collections.emptyList(), fake.left);
        assertEquals("", fake.stored);
    }

    @Test public void closingAnOrdinaryChatLeavesNothing() {
        ChannelPreview.chatClosed(new Screen(ACCOUNT, CHAT));

        assertEquals(Collections.emptyList(), fake.left);
    }

    @Test public void aPreviewTheAppWasKilledInIsLeftOnTheNextStartOnce() {
        fake.stored = "0:777:4242,1:888:5151";

        ChannelPreview.started();
        runPosted();
        ChannelPreview.started();
        runPosted();

        assertEquals(Arrays.asList("0:777:4242 by request", "1:888:5151 by request"), fake.left);
        assertEquals("", fake.stored);
    }

    @Test public void theStoredListSkipsDamagedEntries() {
        List<ChannelPreview.Preview> parsed = ChannelPreview.parse("0:777:4242,junk,1:x:2,2:999:-5");

        assertEquals("0:777:4242,2:999:-5", ChannelPreview.format(parsed));
    }

    @Test public void theJoinsUpdatesComeOutOfTheNewerLayersResult() throws Exception {
        TLRPC.TL_chatInviteJoinResultOk result = new TLRPC.TL_chatInviteJoinResultOk();
        result.updates = new TLRPC.TL_updates();

        Object updates = ChannelPreview.updatesOf(result);

        assertSame(result.updates, updates);
    }

    @Test public void anOlderLayersUpdatesAreTheirOwn() throws Exception {
        TLRPC.TL_updates plain = new TLRPC.TL_updates();

        Object updates = ChannelPreview.updatesOf(plain);

        assertSame(plain, updates);
    }

    @Test public void aJoinWaitingOnABotHasNoUpdates() throws Exception {
        Object updates = ChannelPreview.updatesOf(new TLRPC.TL_chatInviteJoinResultWebView());

        assertNull(updates);
    }

    @Test public void aSwitchThatCantBeReadLeavesTheLinkToTelegram() {
        SettingReadsForTests.breakReads(Settings.CHANNEL_PREVIEW);

        boolean taken = ChannelPreview.offer(new Object(), "abc", ACCOUNT);

        assertFalse(taken);
        assertFalse(HookStatus.missing(FamilyNames.CHANNEL_PREVIEW).isEmpty());
    }
}
