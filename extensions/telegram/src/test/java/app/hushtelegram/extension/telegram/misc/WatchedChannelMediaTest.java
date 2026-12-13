/*
 * Copyright 2026 HushTelegram contributors
 * https://github.com/SysAdminDoc/HushTelegram
 */
package app.hushtelegram.extension.telegram.misc;

import static app.hushtelegram.extension.telegram.misc.WatchedChannelMedia.Choice.*;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import app.hushtelegram.extension.shared.SettingsContextRule;
import app.hushtelegram.extension.shared.Utils;
import app.hushtelegram.extension.shared.diagnostics.HookStatus;
import app.hushtelegram.extension.shared.settings.HushTelegramPause;
import app.hushtelegram.extension.shared.settings.PauseForTests;
import app.hushtelegram.extension.telegram.settings.Settings;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.junit.After;
import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;
import org.telegram.messenger.MessageObject;
import org.telegram.tgnet.TLRPC;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 30)
public class WatchedChannelMediaTest {
    private static final long CHANNEL = -42;
    private static final long OTHER_CHANNEL = -43;
    private static final long USER = 99;
    private static final long LARGE = 21L * 1024 * 1024;

    @Rule public final SettingsContextRule settingsContext = new SettingsContextRule();

    @After public void reset() {
        PauseForTests.resume();
        Settings.KEEP_DELETED_MESSAGES.resetToDefault();
        Utils.getContext().getSharedPreferences("hushtelegram_watched_channel_media", 0).edit().clear().commit();
        HookStatus.clear();
    }

    @Test public void choiceBelongsToUserAndChannelAndDoesNotDownloadOldPosts() throws Exception {
        Settings.KEEP_DELETED_MESSAGES.save(true);
        Controller sameSlot = new Controller(USER);
        send(sameSlot, CHANNEL, 1);
        assertTrue(sameSlot.loader.loads.isEmpty());
        assertEquals(WATCHING, WatchedChannelMedia.flip(sameSlot, CHANNEL));
        assertTrue(sameSlot.loader.loads.isEmpty());

        sameSlot.user.id = USER + 1;
        send(sameSlot, CHANNEL, 2);
        sameSlot.user.id = USER;
        send(sameSlot, OTHER_CHANNEL, 3);
        sameSlot.user.active = false;
        send(sameSlot, CHANNEL, 4);
        sameSlot.user.active = true;
        sameSlot.user.id = 0;
        send(sameSlot, CHANNEL, 5);
        assertTrue(sameSlot.loader.loads.isEmpty());

        Controller anotherSlot = new Controller(USER);
        send(anotherSlot, CHANNEL, 6);
        assertEquals(List.of("6: document of 80 bytes priority 0 cache 0"), anotherSlot.loader.loads);
        assertEquals(STOPPED, WatchedChannelMedia.flip(anotherSlot, CHANNEL));
        Controller reopened = new Controller(USER);
        send(reopened, CHANNEL, 7);
        assertTrue(reopened.loader.loads.isEmpty());
        sameSlot.user.id = USER;
        send(sameSlot, CHANNEL, 8);
        assertTrue(sameSlot.loader.loads.isEmpty());
    }

    @Test public void disabledOrPausedNeverStartsTransfersAndCanForgetAWatchedChannel() throws Exception {
        Controller controller = new Controller(USER);
        assertEquals(DISABLED, WatchedChannelMedia.flip(controller, CHANNEL));
        Settings.KEEP_DELETED_MESSAGES.save(true);
        assertEquals(WATCHING, WatchedChannelMedia.flip(controller, CHANNEL));
        WatchedChannelMedia.onMessages(controller, 1, CHANNEL, List.of(document(1, CHANNEL, 80)));
        Settings.KEEP_DELETED_MESSAGES.save(false);
        send(controller, CHANNEL, 2);
        assertTrue(controller.loader.loads.isEmpty());

        Settings.KEEP_DELETED_MESSAGES.save(true);
        send(controller, CHANNEL, 3);
        PauseForTests.pause(HushTelegramPause.Reason.SWITCH);
        send(controller, CHANNEL, 4);
        assertEquals(STOPPED, WatchedChannelMedia.flip(controller, CHANNEL));
        assertEquals(DISABLED, WatchedChannelMedia.flip(controller, CHANNEL));
        PauseForTests.resume();
        send(controller, CHANNEL, 5);
        assertEquals(List.of("3: document of 80 bytes priority 0 cache 0"), controller.loader.loads);

        assertEquals(WATCHING, WatchedChannelMedia.flip(controller, CHANNEL));
        Settings.KEEP_DELETED_MESSAGES.save(false);
        assertEquals(STOPPED, WatchedChannelMedia.flip(controller, CHANNEL));
        Settings.KEEP_DELETED_MESSAGES.save(true);
        send(controller, CHANNEL, 6);
        assertEquals(List.of("3: document of 80 bytes priority 0 cache 0"), controller.loader.loads);
    }

    @Test public void protectedChannelsCanBeWatchedWhileTheyAreJoinedBroadcasts() throws Exception {
        Settings.KEEP_DELETED_MESSAGES.save(true);
        Controller controller = new Controller(USER);
        TLRPC.Chat chat = controller.chats.get(-CHANNEL);
        chat.noforwards = true;
        chat.megagroup = true;
        assertEquals(UNAVAILABLE, WatchedChannelMedia.flip(controller, CHANNEL));
        chat.megagroup = false;
        assertEquals(WATCHING, WatchedChannelMedia.flip(controller, CHANNEL));

        chat.left = true;
        send(controller, CHANNEL, 1);
        chat.left = false;
        chat.megagroup = true;
        send(controller, CHANNEL, 3);
        controller.chats.put(-CHANNEL, new TLRPC.TL_chat());
        send(controller, CHANNEL, 4);
        controller.chats.remove(-CHANNEL);
        send(controller, CHANNEL, 5);
        assertTrue(controller.loader.loads.isEmpty());

        chat.megagroup = false;
        controller.chats.put(-CHANNEL, chat);
        send(controller, CHANNEL, 6);
        assertEquals(List.of("6: document of 80 bytes priority 0 cache 0"), controller.loader.loads);
    }

    @Test public void mixedBatchDownloadsProtectedAndTimedMediaButSkipsNonAttachmentsAndUnsentPosts() throws Exception {
        Settings.KEEP_DELETED_MESSAGES.save(true);
        Controller controller = new Controller(USER);
        assertEquals(WATCHING, WatchedChannelMedia.flip(controller, CHANNEL));
        MessageObject outgoing = document(2, CHANNEL, 80);
        outgoing.messageOwner.out = true;
        MessageObject unsent = document(3, CHANNEL, 80);
        unsent.messageOwner.send_state = 1;
        MessageObject protectedPost = document(4, CHANNEL, 80);
        protectedPost.messageOwner.noforwards = true;
        MessageObject ephemeralMedia = photo(5);
        ephemeralMedia.messageOwner.media.ttl_seconds = 1;
        MessageObject autoDelete = document(6, CHANNEL, 80);
        autoDelete.messageOwner.ttl_period = 3600;
        MessageObject otherMedia = document(7, CHANNEL, 80);
        TLRPC.MessageMedia nonAttachment = new TLRPC.MessageMedia();
        nonAttachment.document = otherMedia.messageOwner.media.document;
        otherMedia.messageOwner.media = nonAttachment;
        MessageObject large = document(10, CHANNEL, LARGE);
        large.messageOwner.media.document.thumbs.add(size("m"));

        WatchedChannelMedia.onMessages(controller, 0, CHANNEL, Arrays.asList(photo(1),
                outgoing, unsent, protectedPost, ephemeralMedia, autoDelete, otherMedia,
                document(8, OTHER_CHANNEL, 80), document(-9, CHANNEL, 80), null, new MessageObject(),
                document(9, CHANNEL, 0), large));
        assertEquals(List.of("1: photo m.jpg priority 0 cache 0",
                "4: document of 80 bytes priority 0 cache 0", "5: photo m.jpg priority 0 cache 0",
                "6: document of 80 bytes priority 0 cache 0", "10: preview m.jpg priority 0 cache 0",
                "10: document of " + LARGE + " bytes priority 0 cache 0"), controller.loader.loads);
    }

    private static void send(Controller controller, long channel, int id) {
        WatchedChannelMedia.onMessages(controller, 0, channel, List.of(document(id, channel, 80)));
    }

    private static MessageObject photo(int id) {
        TLRPC.TL_messageMediaPhoto media = new TLRPC.TL_messageMediaPhoto();
        media.photo = new TLRPC.TL_photo();
        media.photo.sizes.add(size("m"));
        media.photo.sizes.add(new TLRPC.TL_photoStrippedSize());
        return message(id, CHANNEL, media);
    }

    private static TLRPC.PhotoSize size(String type) {
        TLRPC.PhotoSize size = new TLRPC.TL_photoSize();
        size.type = type;
        return size;
    }

    private static MessageObject document(int id, long channel, long bytes) {
        TLRPC.TL_messageMediaDocument media = new TLRPC.TL_messageMediaDocument();
        media.document = new TLRPC.TL_document();
        media.document.size = bytes;
        return message(id, channel, media);
    }

    private static MessageObject message(int id, long channel, TLRPC.MessageMedia media) {
        TLRPC.Message raw = new TLRPC.Message();
        raw.id = id;
        raw.media = media;
        raw.peer_id = new TLRPC.TL_peerChannel();
        raw.peer_id.channel_id = -channel;
        MessageObject wrapper = new MessageObject();
        wrapper.messageOwner = raw;
        return wrapper;
    }

    public static final class Controller {
        final UserConfig user;
        final Map<Long, TLRPC.Chat> chats = new HashMap<>();
        final KeepDeletedTest.Loader loader = new KeepDeletedTest.Loader();

        Controller(long owner) {
            user = new UserConfig(owner);
            for (long channel : new long[] { CHANNEL, OTHER_CHANNEL }) {
                TLRPC.Chat chat = new TLRPC.TL_channel();
                chat.broadcast = true;
                chat.id = -channel;
                chats.put(chat.id, chat);
            }
        }

        public UserConfig getUserConfig() { return user; }
        public TLRPC.Chat getChat(Long id) { return chats.get(id); }
        public KeepDeletedTest.Loader getFileLoader() { return loader; }
    }

    public static final class UserConfig {
        long id;
        boolean active = true;

        UserConfig(long id) { this.id = id; }
        public long getClientUserId() { return id; }
        public boolean isClientActivated() { return active; }
    }
}
