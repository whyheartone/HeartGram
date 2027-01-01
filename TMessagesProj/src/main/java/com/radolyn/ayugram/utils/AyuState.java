/*
 * This is the source code of AyuGram for Android.
 *
 * We do not and cannot prevent the use of our code,
 * but be respectful and credit the original author.
 *
 * Copyright @Radolyn, 2023
 */

package com.radolyn.ayugram.utils;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.concurrent.ConcurrentHashMap;

/** One transient delete selection per account. Both the UI and storage queues use it. */
public final class AyuState {
    private static final ConcurrentHashMap<Integer, AyuState> accounts = new ConcurrentHashMap<>();
    private final AyuStateVariable hideSelection = new AyuStateVariable();
    private final HashMap<Long, HashSet<Integer>> deletePermitted = new HashMap<>();
    private final HashMap<Long, HashSet<Integer>> deleteKept = new HashMap<>();

    private AyuState() {}

    public static AyuState forAccount(int account) {
        return accounts.computeIfAbsent(account, ignored -> new AyuState());
    }

    public static void clearAccount(int account) {
        accounts.remove(account);
    }

    public synchronized void setHideSelection(boolean val, int resetAfter) {
        hideSelection.val = val;
        hideSelection.resetAfter = resetAfter;
    }

    public synchronized boolean getHideSelection() {
        return hideSelection.process();
    }

    public synchronized void permitDeleteMessage(long dialogId, int messageId) {
        deletePermitted.computeIfAbsent(dialogId, ignored -> new HashSet<>()).add(messageId);
    }

    public synchronized boolean isDeletePermitted(long dialogId, int messageId) {
        var ids = deletePermitted.get(dialogId);
        return ids != null && ids.contains(messageId);
    }

    public synchronized void keepDeletedMessages(long dialogId, ArrayList<Integer> messageIds) {
        var old = deletePermitted.get(dialogId);
        if (old != null) {
            for (int id : messageIds) old.remove(id);
            if (old.isEmpty()) deletePermitted.remove(dialogId);
        }
        deleteKept.computeIfAbsent(dialogId, ignored -> new HashSet<>()).addAll(messageIds);
    }

    public synchronized boolean registerLocalDeletion(long dialogId, int messageId) {
        var ids = deleteKept.get(dialogId);
        if (ids != null && ids.contains(messageId)) return false;
        permitDeleteMessage(dialogId, messageId);
        return true;
    }

    public synchronized void releaseKeptMessages(long dialogId) {
        deleteKept.remove(dialogId);
    }

    public synchronized void messageDeleted(long dialogId, int messageId) {
        var ids = deletePermitted.get(dialogId);
        if (ids == null) return;
        ids.remove(messageId);
        if (ids.isEmpty()) deletePermitted.remove(dialogId);
    }
}
