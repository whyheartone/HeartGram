package app.heartgram.player;

import android.content.SharedPreferences;
import java.util.List;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Set;
import java.util.WeakHashMap;
import app.heartgram.HeartGramPrefs;
import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.DialogObject;
import org.telegram.messenger.FileLog;
import org.telegram.messenger.LocaleController;
import org.telegram.messenger.MessageObject;
import org.telegram.messenger.MessagesController;
import org.telegram.messenger.R;
import org.telegram.messenger.UserConfig;
import org.telegram.tgnet.TLRPC;
import org.telegram.ui.ActionBar.BaseFragment;

public final class VoiceBookmarks {
    public static final String ENABLED_KEY = "voice_timestamp_bookmarks_enabled";

    private VoiceBookmarks() {}

    public static String menuLabel() { return LocaleController.getString(R.string.HgVoiceMarks); }

    public static boolean canOpen(MessageObject message) {
        return HeartGramPrefs.prefs().getBoolean(ENABLED_KEY, false) && scope(message) != null;
    }

    private static VoiceBookmarkStore.Scope scope(MessageObject message) {
        if (message == null || message.currentAccount != UserConfig.selectedAccount
                || message.messageOwner == null || message.getId() <= 0 || !message.isSent()
                || message.deleted || message.isAyuDeleted() || message.eventId != 0 || message.scheduled
                || !message.isVoice() || message.isVoiceOnce() || message.isSecretMedia() || message.isEphemeral()
                || DialogObject.isEncryptedDialog(message.getDialogId()) || message.getDialogId() == 0
                || message.messageOwner.noforwards || message.messageOwner.ttl != 0 || message.messageOwner.ttl_period > 0
                || message.messageOwner.destroyTime != 0
                || !(message.messageOwner.media instanceof TLRPC.TL_messageMediaDocument)
                || message.messageOwner.media.ttl_seconds != 0 || message.getDuration() <= 0
                || MessagesController.getInstance(message.currentAccount).isPeerNoForwards(message.getDialogId())) return null;
        TLRPC.Document document = message.getDocument();
        long user = UserConfig.getInstance(message.currentAccount).getClientUserId();
        if (user == 0 || document == null || document.id == 0 || message.messageOwner.peer_id == null) return null;
        return new VoiceBookmarkStore.Scope(message.currentAccount, user, message.getDialogId(),
                message.messageOwner.peer_id.channel_id, message.getId(), document.id);
    }

    private static boolean valid(BaseFragment fragment, MessageObject message, VoiceBookmarkStore.Scope expected) {
        return fragment.getParentActivity() != null && fragment.getCurrentAccount() == expected.account()
                && canOpen(message) && expected.equals(scope(message));
    }

    /** Visible waveform subscribers, on the UI thread, not retained beyond their cell. */
    private static final Set<Runnable> waveformListeners = Collections.newSetFromMap(new WeakHashMap<>());
    private static final SharedPreferences.OnSharedPreferenceChangeListener preferenceListener = (p, key) -> {
        if (ENABLED_KEY.equals(key) || key == null) refreshWaveforms();
    };
    private static boolean listeningForPreferences;

    public static void observeWaveform(Runnable listener) {
        waveformListeners.add(listener);
        if (!listeningForPreferences) {
            listeningForPreferences = true;
            HeartGramPrefs.prefs().registerOnSharedPreferenceChangeListener(preferenceListener);
        }
    }

    public static void forgetWaveform(Runnable listener) {
        waveformListeners.remove(listener);
    }

    private static void refreshWaveforms() {
        AndroidUtilities.runOnUIThread(() -> {
            for (Runnable listener : new ArrayList<>(waveformListeners)) listener.run();
        });
    }

    /** Snapshot of one bound voice; no file/SharedPreferences operations on the draw path. */
    public static final class WaveformMarks {
        private final VoiceBookmarkStore.Scope binding;
        public final float[] positions;
        public final String[] names;

        private WaveformMarks(VoiceBookmarkStore.Scope binding, float[] positions, String[] names) {
            this.binding = binding;
            this.positions = positions;
            this.names = names;
        }

        public boolean matches(MessageObject message) {
            if (message == null || message.currentAccount != binding.account()
                    || UserConfig.selectedAccount != binding.account()
                    || UserConfig.getInstance(binding.account()).getClientUserId() != binding.user()
                    || message.messageOwner == null || message.deleted || message.isAyuDeleted()
                    || message.scheduled || message.eventId != 0 || message.getId() != binding.message()
                    || message.getDialogId() != binding.dialog()
                    || message.messageOwner.noforwards || message.messageOwner.ttl != 0
                    || message.messageOwner.ttl_period > 0 || message.messageOwner.destroyTime != 0
                    || message.messageOwner.media == null || message.messageOwner.media.ttl_seconds != 0
                    || message.messageOwner.peer_id == null
                    || message.messageOwner.peer_id.channel_id != binding.channel()) return false;
            TLRPC.Document document = message.getDocument();
            return document != null && document.id == binding.document()
                    && !MessagesController.getInstance(binding.account()).isPeerNoForwards(binding.dialog());
        }
    }

    public static WaveformMarks waveformMarks(MessageObject message) {
        if (!HeartGramPrefs.prefs().getBoolean(ENABLED_KEY, false)) return null;
        VoiceBookmarkStore.Scope binding = scope(message);
        if (binding == null) return null;
        try {
            List<VoiceBookmarkStore.Mark> marks = VoiceBookmarkStore.list(binding);
            if (marks.isEmpty()) return null;
            double durationMs = message.getDuration() * 1000.0;
            float[] positions = new float[marks.size()];
            String[] names = new String[marks.size()];
            int count = 0;
            for (VoiceBookmarkStore.Mark mark : marks) {
                if (mark.timeMs() >= 0 && mark.timeMs() < durationMs) {
                    positions[count] = (float) (mark.timeMs() / durationMs);
                    names[count++] = mark.name();
                }
            }
            return count == 0 ? null : new WaveformMarks(binding,
                    count == positions.length ? positions : java.util.Arrays.copyOf(positions, count),
                    count == names.length ? names : java.util.Arrays.copyOf(names, count));
        } catch (Exception e) {
            FileLog.e(e);
            return null;
        }
    }

    public static void show(BaseFragment fragment, MessageObject message) {
        if (!canOpen(message)) return;
        VoiceBookmarkStore.Scope binding = scope(message);
        if (binding != null && valid(fragment, message, binding)) {
            new VoiceBookmarkEditor(fragment, message, binding).show();
        }
    }

    static boolean isEditorBindingValid(BaseFragment fragment, MessageObject message, VoiceBookmarkStore.Scope binding) {
        return valid(fragment, message, binding);
    }

    static boolean changeAtMs(VoiceBookmarkStore.Scope binding, String id, long timeMs, String title) {
        try {
            if (VoiceBookmarkStore.changeAtMs(binding, id, timeMs, title)) {
                refreshWaveforms();
                return true;
            }
        } catch (Exception e) {
            FileLog.e(e);
        }
        return false;
    }

    public static void clearDeleted(int account, long channel, List<Integer> ids) {
        if (VoiceBookmarkStore.removeDeleted(account, UserConfig.getInstance(account).getClientUserId(), channel, ids, null)) refreshWaveforms();
    }

    public static void clearDialog(int account, long dialog) {
        if (VoiceBookmarkStore.removeDeleted(account, UserConfig.getInstance(account).getClientUserId(), 0, null, dialog)) refreshWaveforms();
    }

    public static void clearAccount(int account) {
        VoiceBookmarkStore.eraseAccount(account);
        refreshWaveforms();
    }
}
