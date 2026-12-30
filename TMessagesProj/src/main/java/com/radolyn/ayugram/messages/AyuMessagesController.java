/*
 * This is the source code of AyuGram for Android.
 *
 * We do not and cannot prevent the use of our code,
 * but be respectful and credit the original author.
 *
 * Copyright @Radolyn, 2023
 */

package com.radolyn.ayugram.messages;

import android.os.Environment;
import android.text.TextUtils;

import com.radolyn.ayugram.AyuConstants;
import com.radolyn.ayugram.AyuUtils;
import com.radolyn.ayugram.database.AyuData;
import com.radolyn.ayugram.database.dao.DeletedMessageDao;
import com.radolyn.ayugram.database.dao.EditedMessageDao;
import com.radolyn.ayugram.database.entities.DeletedMessage;
import com.radolyn.ayugram.database.entities.DeletedMessageFull;
import com.radolyn.ayugram.database.entities.DeletedMessageReaction;
import com.radolyn.ayugram.database.entities.EditedMessage;
import com.radolyn.ayugram.proprietary.AyuMessageUtils;
import com.radolyn.ayugram.utils.AyuState;
import com.radolyn.ayugram.proprietary.AyuHistoryHook;

import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.ApplicationLoader;
import org.telegram.messenger.FileLoader;
import org.telegram.messenger.FileLog;
import org.telegram.messenger.ImageLoader;
import org.telegram.messenger.NotificationCenter;
import org.telegram.messenger.MessageObject;
import org.telegram.messenger.UserConfig;
import org.telegram.messenger.Utilities;
import org.telegram.tgnet.TLRPC;
import org.telegram.tlgen.*;

import java.io.File;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Callable;

import tw.nekomimi.nekogram.utils.FileUtil;
import xyz.nextalone.nagram.NaConfig;

public class AyuMessagesController {
    public static final String attachmentsSubfolder = "Saved Attachments";
    public static final File attachmentsPath = new File(new File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS), AyuConstants.APP_NAME), attachmentsSubfolder);

    public static File getViewOnceDirectory() {
        return new File(ApplicationLoader.applicationContext.getFilesDir(), "ayu-view-once");
    }
    private static final class Holder {
        static final AyuMessagesController INSTANCE = new AyuMessagesController();
    }

    private volatile EditedMessageDao editedMessageDao;
    private volatile DeletedMessageDao deletedMessageDao;

    private AyuMessagesController() {
        initializeAttachmentsFolder();
        AyuSavePreferences.loadAllExclusions();

        refreshDaos();
    }

    public void refreshDaos() {
        editedMessageDao = AyuData.getEditedMessageDao();
        deletedMessageDao = AyuData.getDeletedMessageDao();
    }

    private <T> T withDaoRetry(String tag, Callable<T> callable) {
        try {
            return callable.call();
        } catch (Exception e) {
            FileLog.e(tag, e);
        }

        try {
            refreshDaos();
            return callable.call();
        } catch (Exception e) {
            FileLog.e(tag, e);
        }

        return null;
    }

    private static void initializeAttachmentsFolder() {
        try {
            File nomediaFile = new File(attachmentsPath, ".nomedia");
            if (attachmentsPath.exists() || attachmentsPath.mkdirs()) {
                AndroidUtilities.createEmptyFile(nomediaFile);
            }
            if (!nomediaFile.exists()) {
                File randomFile = new File(attachmentsPath, AyuUtils.generateRandomString(4));
                AndroidUtilities.createEmptyFile(randomFile);
                if (!randomFile.renameTo(nomediaFile)) {
                    if (!randomFile.delete()) {
                        randomFile.deleteOnExit();
                    }
                    FileLog.e("Failed to rename random .nomedia file to the correct name");
                } else {
                    FileLog.d("Created .nomedia file in attachments folder by renaming a random file");
                }
            } else {
                FileLog.d(".nomedia file already exists in attachments folder");
            }
        } catch (Exception e) {
            FileLog.e("initializeAttachmentsFolder", e);
        }
    }

    public static AyuMessagesController getInstance() {
        return Holder.INSTANCE;
    }

    public void onMessageEdited(AyuSavePreferences prefs, TLRPC.Message newMessage) {
        AyuHistoryIo.post(() -> {
            try {
                onMessageEditedInner(prefs, newMessage, false);
            } catch (Exception e) {
                FileLog.e("onMessageEdited", e);
            }
        });
    }

    public void onMessageEditedForce(AyuSavePreferences prefs) {
        AyuHistoryIo.post(() -> {
            try {
                onMessageEditedInner(prefs, prefs.getMessage(), true);
            } catch (Exception e) {
                FileLog.e("onMessageEditedForce", e);
            }
        });
    }

    private void onMessageEditedInner(AyuSavePreferences prefs, TLRPC.Message newMessage, boolean force) {
        if (!AyuSavePreferences.saveEditedMessageFor(prefs.getDialogId(), prefs.getFromUserId())) {
            return;
        }
        if (!AyuSavePreferences.saveInDialogFolder(prefs.getAccountId(), prefs.getDialogId())) {
            return;
        }
        var oldMessage = prefs.getMessage();

        boolean sameMedia = isSameMedia(newMessage, force, oldMessage);

        if (sameMedia && TextUtils.equals(oldMessage.message, newMessage.message)) {
            return;
        }

        var revision = new EditedMessage();
        AyuMessageUtils.map(prefs, revision);
        AyuMessageUtils.mapMedia(prefs, revision, !sameMedia);

        if (!sameMedia && !TextUtils.isEmpty(revision.mediaPath)) {
            var lastRevision = withDaoRetry(
                    "onMessageEditedInner#getLastRevision",
                    () -> editedMessageDao.getLastRevision(prefs.getUserId(), prefs.getDialogId(), prefs.getMessageId())
            );

            if (lastRevision != null && !TextUtils.equals(revision.mediaPath, lastRevision.mediaPath) && lastRevision.mediaPath != null && !lastRevision.mediaPath.contains(attachmentsSubfolder)) {
                // update previous revisions to reflect media change
                // like, there's no previous file, so replace it with one we copied before...
                withDaoRetry(
                        "onMessageEditedInner#updateAttachmentForRevisionsBetweenDates",
                        () -> {
                            editedMessageDao.updateAttachmentForRevisionsBetweenDates(prefs.getUserId(), prefs.getDialogId(), prefs.getMessageId(), lastRevision.mediaPath, revision.mediaPath);
                            return null;
                        }
                );
            }
        }

        withDaoRetry(
                "onMessageEditedInner#insert",
                () -> {
                    editedMessageDao.insert(revision);
                    return null;
                }
        );

        AndroidUtilities.runOnUIThread(() -> NotificationCenter.getInstance(prefs.getAccountId()).postNotificationName(AyuConstants.MESSAGE_EDITED_NOTIFICATION, prefs.getDialogId(), prefs.getMessageId()));
    }

    private static boolean isSameMedia(TLRPC.Message newMessage, boolean force, TLRPC.Message oldMessage) {
        boolean sameMedia = oldMessage.media == newMessage.media ||
                (oldMessage.media != null && newMessage.media != null && oldMessage.media.getClass() == newMessage.media.getClass());
        if (oldMessage.media instanceof TLRPC.TL_messageMediaPhoto && newMessage.media instanceof TLRPC.TL_messageMediaPhoto && oldMessage.media.photo != null && newMessage.media.photo != null) {
            sameMedia = oldMessage.media.photo.id == newMessage.media.photo.id;
        } else if (oldMessage.media instanceof TLRPC.TL_messageMediaDocument && newMessage.media instanceof TLRPC.TL_messageMediaDocument && oldMessage.media.document != null && newMessage.media.document != null) {
            sameMedia = oldMessage.media.document.id == newMessage.media.document.id;
        }

        if (force) {
            sameMedia = false;
        }
        return sameMedia;
    }

    public void onMessageDeleted(AyuSavePreferences prefs) {
        onMessageDeleted(prefs, true);
    }

    public static void keepOutgoingViewOnceFile(TLRPC.Message message, int accountId, String originalAttachmentPath) {
        if (!AyuMessageUtils.isViewOnceMedia(message) || !MessageObject.isOut(message)) return;
        final long dialogId = MessageObject.getDialogId(message);
        if (!AyuMessageUtils.shouldSaveMedia(accountId, dialogId)) return;
        AyuSavePreferences prefs = new AyuSavePreferences(message, accountId);
        prefs.setDialogId(dialogId);
        if (AyuSavePreferences.saveDeletedMessageFor(accountId, dialogId, prefs.getFromUserId())) {
            if (!TextUtils.isEmpty(originalAttachmentPath)) {
                AyuMessageUtils.copyViewOnceAttachment(prefs, new File(originalAttachmentPath));
            }
            AyuMessageUtils.stageViewOnceMessage(prefs);
        }
    }

    public static void downloadIncomingRound(MessageObject message) {
        if (message.isOut() || !message.isRoundVideo() || message.isAyuDeleted() || message.getDocument() == null
                || !AyuMessageUtils.shouldSaveMedia(message.currentAccount, message.getDialogId())) return;
        AyuHistoryIo.post(() -> {
            AyuSavePreferences prefs = new AyuSavePreferences(message.messageOwner, message.currentAccount);
            prefs.setDialogId(message.getDialogId());
            if (!AyuSavePreferences.saveDeletedMessageFor(prefs.getAccountId(), prefs.getDialogId(), prefs.getFromUserId())) return;
            boolean viewOnce = AyuMessageUtils.isViewOnceMedia(prefs.getMessage());
            if (viewOnce && AyuMessageUtils.copyViewOnceAttachment(prefs).isFile()) {
                AyuMessageUtils.stageViewOnceMessage(prefs);
                return;
            }
            FileLoader loader = FileLoader.getInstance(message.currentAccount);
            if (!viewOnce && loader.getPathToMessage(prefs.getMessage()).isFile()) return;
            loader.loadFile(message.getDocument(), message, FileLoader.PRIORITY_NORMAL,
                    viewOnce ? (message.shouldEncryptPhotoOrVideo() ? ImageLoader.CACHE_TYPE_ENCRYPTED : 1) : 0);
        });
    }

    public static void stageDownloadedRound(MessageObject message, File file) {
        if (message.isOut() || !message.isRoundOnce()
                || !AyuMessageUtils.shouldSaveMedia(message.currentAccount, message.getDialogId())) return;
        AyuHistoryIo.post(() -> {
            if (!AyuMessageUtils.isViewOnceMedia(message.messageOwner)) return;
            AyuSavePreferences prefs = new AyuSavePreferences(message.messageOwner, message.currentAccount);
            prefs.setDialogId(message.getDialogId());
            if (AyuSavePreferences.saveDeletedMessageFor(prefs.getAccountId(), prefs.getDialogId(), prefs.getFromUserId())
                    && AyuMessageUtils.copyViewOnceAttachment(prefs, file).isFile()) {
                AyuMessageUtils.stageViewOnceMessage(prefs);
            }
        });
    }

    public TLRPC.Message recoverViewOnce(AyuSavePreferences prefs) {
        return recoverViewOnce(prefs.getAccountId(), prefs.getDialogId(), prefs.getMessageId(), prefs);
    }

    public TLRPC.Message recoverViewOnce(int accountId, long dialogId, int messageId, AyuSavePreferences prefs) {
        if (AyuState.isDeletePermitted(dialogId, messageId)
                || !AyuMessageUtils.shouldSaveMedia(accountId, dialogId)) return null;
        final long userId = UserConfig.getInstance(accountId).getClientUserId();
        final TLRPC.Message staged = AyuMessageUtils.readStagedViewOnce(userId, dialogId, messageId);
        if (staged != null) {
            prefs = new AyuSavePreferences(staged, accountId);
        }
        if (prefs != null && AyuMessageUtils.isViewOnceMedia(prefs.getMessage())) {
            // Validate the copy before adding a row. A failed download can still be retried.
            if (AyuSavePreferences.saveDeletedMessageFor(accountId, dialogId, prefs.getFromUserId())
                    && AyuMessageUtils.copyViewOnceAttachment(prefs).isFile()) {
                onMessageDeleted(prefs, false);
            }
        }
        DeletedMessageFull saved = getMessage(userId, dialogId, messageId);
        if (saved == null || saved.message == null || TextUtils.isEmpty(saved.message.mediaPath)) return null;
        File file = new File(saved.message.mediaPath);
        if (!AyuMessagesController.getViewOnceDirectory().equals(file.getParentFile()) || !file.isFile()) return null;
        TLRPC.Message recovered = AyuHistoryHook.map(saved, accountId);
        if (recovered.media == null || !AyuSavePreferences.saveDeletedMessageFor(accountId, dialogId,
                recovered.from_id == null ? 0 : recovered.from_id.user_id)) return null;
        AyuMessageUtils.clearStagedViewOnce(userId, dialogId, messageId);
        return recovered;
    }

    public void onMessageDeleted(AyuSavePreferences prefs, boolean useQueue) {
        if (prefs.getMessage() == null) {
            return;
        }
        try {
            if (useQueue) {
                AyuHistoryIo.post(() -> onMessageDeletedInner(prefs));
            } else {
                onMessageDeletedInner(prefs);
            }
        } catch (Exception e) {
            FileLog.e("onMessageDeleted", e);
        }
    }

    private void onMessageDeletedInner(AyuSavePreferences prefs) {
        if (!AyuSavePreferences.saveDeletedMessageFor(prefs.getAccountId(), prefs.getDialogId(), prefs.getFromUserId())) {
            return;
        }

        Boolean exists = withDaoRetry(
                "onMessageDeletedInner#exists",
                () -> deletedMessageDao.exists(prefs.getUserId(), prefs.getDialogId(), prefs.getTopicId(), prefs.getMessageId())
        );

        if (exists == null) {
            return;
        }
        if (exists) {
            final String savedPath = getMediaPath(prefs.getUserId(), prefs.getDialogId(), prefs.getMessageId());
            if (prefs.getMessage().media != null && (TextUtils.isEmpty(savedPath) || !new java.io.File(savedPath).isFile())) {
                final DeletedMessage attachment = new DeletedMessage();
                AyuMessageUtils.mapMedia(prefs, attachment, true);
                if (!TextUtils.isEmpty(attachment.mediaPath) && new java.io.File(attachment.mediaPath).isFile()) {
                    deletedMessageDao.replaceMedia(prefs.getUserId(), prefs.getDialogId(), prefs.getMessageId(),
                            savedPath, attachment.mediaPath, attachment.documentType, attachment.mimeType,
                            attachment.documentAttributesSerialized, attachment.thumbsSerialized, attachment.hqThumbPath);
                }
            }
            return;
        }

        var deletedMessage = new DeletedMessage();
        deletedMessage.userId = prefs.getUserId();
        deletedMessage.dialogId = prefs.getDialogId();
        deletedMessage.messageId = prefs.getMessageId();
        deletedMessage.entityCreateDate = prefs.getRequestCatchTime();

        var msg = prefs.getMessage();

        FileLog.d("saving message " + prefs.getMessageId() + " for " + prefs.getDialogId() + " with topic " + prefs.getTopicId());

        AyuMessageUtils.map(prefs, deletedMessage);
        AyuMessageUtils.mapMedia(prefs, deletedMessage, true);

        Long fakeMsgId = withDaoRetry(
                "onMessageDeletedInner#insert",
                () -> deletedMessageDao.insert(deletedMessage)
        );

        if (fakeMsgId == null) {
            return;
        }

        if (msg != null && msg.reactions != null && NaConfig.INSTANCE.getAyuSaveReactions().Bool()) {
            processDeletedReactions(fakeMsgId, msg.reactions);
        }
    }

    private void processDeletedReactions(long fakeMessageId, TLGen_MessageReactions reactions) {
        for (var reaction : reactions.results) {
            if (reaction.reaction instanceof TLRPC.TL_reactionEmpty) {
                continue;
            }

            var deletedReaction = new DeletedMessageReaction();
            deletedReaction.deletedMessageId = fakeMessageId;
            deletedReaction.count = reaction.count;
            deletedReaction.selfSelected = reaction.chosen;

            if (reaction.reaction instanceof TLRPC.TL_reactionEmoji) {
                deletedReaction.emoticon = ((TLRPC.TL_reactionEmoji) reaction.reaction).emoticon;
            } else if (reaction.reaction instanceof TLRPC.TL_reactionCustomEmoji) {
                deletedReaction.documentId = ((TLRPC.TL_reactionCustomEmoji) reaction.reaction).document_id;
                deletedReaction.isCustom = true;
            } else {
                continue;
            }

            withDaoRetry(
                    "processDeletedReactions#insertReaction",
                    () -> {
                        deletedMessageDao.insertReaction(deletedReaction);
                        return null;
                    }
            );
        }
    }

    public boolean hasAnyRevisions(long userId, long dialogId, int messageId) {
        return editedMessageDao.hasAnyRevisions(userId, dialogId, messageId);
    }

    public List<EditedMessage> getRevisions(long userId, long dialogId, int messageId) {
        return editedMessageDao.getAllRevisions(userId, dialogId, messageId);
    }

    public DeletedMessageFull getMessage(long userId, long dialogId, int messageId) {
        return deletedMessageDao.getMessage(userId, dialogId, messageId);
    }

    public String getMediaPath(long userId, long dialogId, int messageId) {
        return deletedMessageDao.getMediaPath(userId, dialogId, messageId);
    }

    public List<DeletedMessageFull> getMessages(long userId, long dialogId, long startId, long endId, int limit) {
        return deletedMessageDao.getMessages(userId, dialogId, startId, endId, limit);
    }

    public List<DeletedMessageFull> getTopicMessages(long userId, long dialogId, long topicId, long startId, long endId, int limit) {
        return deletedMessageDao.getTopicMessages(userId, dialogId, topicId, startId, endId, limit);
    }

    public List<DeletedMessageFull> getThreadMessages(long userId, long dialogId, long threadMessageId, long startId, long endId, int limit) {
        return deletedMessageDao.getThreadMessages(userId, dialogId, threadMessageId, startId, endId, limit);
    }

    public List<DeletedMessageFull> getMessagesGroupedIn(long userId, long dialogId, List<Long> groupedIds) {
        if (groupedIds == null || groupedIds.isEmpty()) {
            return new ArrayList<>();
        }
        return deletedMessageDao.getMessagesGroupedIn(userId, dialogId, groupedIds);
    }

    public List<Integer> getExistingMessageIds(long userId, long dialogId, List<Integer> messageIds) {
        if (messageIds == null || messageIds.isEmpty()) {
            return new ArrayList<>();
        }
        return deletedMessageDao.getExistingMessageIds(userId, dialogId, messageIds);
    }

    public List<DeletedMessageFull> getMessagesByIds(long userId, long dialogId, List<Integer> messageIds) {
        if (messageIds == null || messageIds.isEmpty()) {
            return new ArrayList<>();
        }
        return deletedMessageDao.getMessagesByIds(userId, dialogId, messageIds);
    }

    public void delete(long userId, long dialogId, int messageId) {
        var msg = getMessage(userId, dialogId, messageId);
        if (msg == null) {
            return;
        }

        deletedMessageDao.delete(userId, dialogId, messageId);

        HistoryAttachments.removeUnused(deletedMessageDao, java.util.Collections.singleton(msg.message.mediaPath),
                attachmentsPath, getViewOnceDirectory());
    }

    public void deleteMessages(long userId, long dialogId, List<Integer> messageIds) {
        if (messageIds == null || messageIds.isEmpty()) {
            return;
        }

        final List<DeletedMessageFull> saved = getMessagesByIds(userId, dialogId, messageIds);
        deletedMessageDao.deleteMessages(userId, dialogId, messageIds);
        editedMessageDao.deleteByDialogIdAndMessageIds(userId, dialogId, messageIds);
        List<String> paths = new ArrayList<>();
        for (DeletedMessageFull msg : saved) paths.add(msg.message.mediaPath);
        HistoryAttachments.removeUnused(deletedMessageDao, paths, getViewOnceDirectory());
    }

    public void deleteRevision(long fakeId) {
        String mediaPath = editedMessageDao.getMediaPathByFakeId(fakeId);
        int deleted = editedMessageDao.deleteByFakeId(fakeId);
        if (deleted == 0) {
            return;
        }
        HistoryAttachments.removeUnused(deletedMessageDao, java.util.Collections.singleton(mediaPath),
                attachmentsPath, getViewOnceDirectory());
    }

    /** Legacy plugin API. Resolve the account on the caller's thread, before the queued work. */
    public void deleteCurrent(long dialogId, long mergeDialogId, Runnable callback) {
        long userId = UserConfig.getInstance(UserConfig.selectedAccount).getClientUserId();
        deleteCurrent(userId, dialogId, mergeDialogId, success -> {
            if (success && callback != null) callback.run();
        });
    }

    public static void deleteCurrent(long userId, long dialogId, long mergeDialogId,
                                     Utilities.Callback<Boolean> callback) {
        AyuHistoryIo.post(() -> {
            boolean cleared = false;
            try {
                if (userId != 0 && dialogId != 0) {
                    var database = AyuData.getDatabase();
                    DeletedMessageDao deleted = database.deletedMessageDao();
                    EditedMessageDao edited = database.editedMessageDao();
                    List<String> paths = new ArrayList<>();
                    database.runInTransaction(() -> {
                        clearDialog(deleted, edited, userId, dialogId, paths);
                        if (mergeDialogId != 0 && mergeDialogId != dialogId) {
                            clearDialog(deleted, edited, userId, mergeDialogId, paths);
                        }
                    });
                    cleared = true;
                    HistoryAttachments.removeUnused(deleted, paths, attachmentsPath, getViewOnceDirectory());
                }
            } catch (RuntimeException e) {
                FileLog.e("AyuMessagesController: clear dialog", e);
            } finally {
                final boolean success = cleared;
                if (callback != null) AndroidUtilities.runOnUIThread(() -> callback.run(success));
            }
        });
    }

    private static void clearDialog(DeletedMessageDao deleted, EditedMessageDao edited, long userId,
                                    long dialogId, List<String> paths) {
        paths.addAll(deleted.mediaPathsForDialog(userId, dialogId));
        deleted.deleteDialogReactions(userId, dialogId);
        deleted.deleteDialog(userId, dialogId);
        edited.deleteDialog(userId, dialogId);
    }

    public boolean isAyuDeletedMessageId(long userId, long dialogId, int messageId) {
        if (userId == 0 || dialogId == 0 || messageId == 0) {
            return false;
        }
        return AyuMessagesController.getInstance().getMessage(userId, dialogId, messageId) != null;
    }

    public int getDeletedCount(long userId, long dialogId) {
        return deletedMessageDao.countByDialog(userId, dialogId);
    }

    public List<DeletedMessageFull> getLatestMessages(long userId, long dialogId, int limit) {
        return deletedMessageDao.getLatestMessages(userId, dialogId, limit);
    }

    public List<DeletedMessageFull> getOlderMessagesBefore(long userId, long dialogId, int before, int limit) {
        return deletedMessageDao.getOlderMessagesBefore(userId, dialogId, before, limit);
    }

    public void updateMediaPath(long userId, long dialogId, int messageId, String newPath) {
        deletedMessageDao.updateMediaPathIfEmpty(userId, dialogId, messageId, newPath);
    }

    public void clean() {
        try {
            AyuData.clean();
        } finally {
            AyuData.create();
            refreshDaos();
        }
        cleanAttachmentsFolder();
    }

    private void cleanAttachmentsFolder() {
        FileUtil.deleteDirectory(attachmentsPath);
        FileUtil.deleteDirectory(getViewOnceDirectory());
        initializeAttachmentsFolder();
    }
}
