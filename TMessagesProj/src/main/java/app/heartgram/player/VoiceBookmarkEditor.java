package app.heartgram.player;

import android.content.Context;
import android.content.res.ColorStateList;
import android.text.InputFilter;
import android.text.InputType;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.EditText;
import android.widget.ImageButton;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.SeekBar;
import android.widget.TextView;

import androidx.core.graphics.ColorUtils;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;

import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.FileLog;
import org.telegram.messenger.LocaleController;
import org.telegram.messenger.MediaController;
import org.telegram.messenger.MessageObject;
import org.telegram.messenger.R;
import org.telegram.messenger.UserConfig;
import org.telegram.tgnet.TLRPC;
import org.telegram.ui.ActionBar.BottomSheet;
import org.telegram.ui.ActionBar.BaseFragment;
import org.telegram.ui.ActionBar.Theme;

/** Inline editor using the normal player. Opening and selecting never starts a download or playback. */
final class VoiceBookmarkEditor {
    private final BaseFragment fragment;
    private final MessageObject message;
    private final VoiceBookmarkStore.Scope binding;
    private final Context context;
    private final Theme.ResourcesProvider resources;
    private final MediaController player;
    private final int endMs;
    private final HashMap<String, String> drafts = new HashMap<>();

    private BottomSheet dialog;
    private VoiceMarkTimeline wave;
    private LinearLayout chips;
    private TextView cursorText, playbackText, error;
    private ImageButton play;
    private Button save, remove, atPlayback;
    private int playIcon;
    private EditText name;
    private List<VoiceBookmarkStore.Mark> marks = new ArrayList<>();
    private VoiceBookmarkStore.Mark selected;
    private boolean trackingTouch;
    private int gestureStartMs, cursorMs;

    VoiceBookmarkEditor(BaseFragment fragment, MessageObject message, VoiceBookmarkStore.Scope binding) {
        this.fragment = fragment;
        this.message = message;
        this.binding = binding;
        this.context = fragment.getParentActivity();
        this.resources = fragment.getResourceProvider();
        this.player = MediaController.getInstance();
        endMs = (int) Math.max(0, Math.min(Integer.MAX_VALUE, Math.ceil(message.getDuration() * 1000) - 1));
        if (samePlayingVoice()) cursorMs = clamp(player.getProgressMs(message));
    }

    private boolean valid() { return VoiceBookmarks.isEditorBindingValid(fragment, message, binding); }
    private int clamp(long ms) { return (int) Math.max(0, Math.min(ms, endMs)); }
    private static int dp(float value) { return AndroidUtilities.dp(value); }
    private static String label(int res) { return LocaleController.getString(res); }

    private boolean samePlayingVoice() {
        MessageObject track = player.getPlayingMessageObject();
        return track != null && UserConfig.selectedAccount == binding.account()
                && UserConfig.getInstance(binding.account()).getClientUserId() == binding.user()
                && track.currentAccount == binding.account() && track.getId() == binding.message()
                && track.getDialogId() == binding.dialog() && track.getDocument() != null
                && track.getDocument().id == binding.document();
    }

    void show() {
        if (context == null || !valid()) return;
        int ink = Theme.getColor(Theme.key_dialogTextBlack, resources);
        int secondary = Theme.getColor(Theme.key_dialogTextGray2, resources);
        int accent = Theme.getColor(Theme.key_dialogTextBlue2, resources);

        ScrollView scroll = new ScrollView(context);
        scroll.setFillViewport(false);
        scroll.setNestedScrollingEnabled(true);
        LinearLayout content = new LinearLayout(context);
        content.setOrientation(LinearLayout.VERTICAL);
        content.setPadding(dp(16), 0, dp(16), dp(8));
        content.setFocusableInTouchMode(true);
        scroll.addView(content);
        LinearLayout controls = new LinearLayout(context);
        controls.setGravity(Gravity.CENTER_VERTICAL);
        content.addView(controls, fullWidth());
        play = new ImageButton(context, null, android.R.attr.borderlessButtonStyle);
        play.setImageTintList(ColorStateList.valueOf(accent));
        play.setContentDescription(label(R.string.HgVoiceEditorPlay));
        play.setOnClickListener(v -> togglePlayback());
        controls.addView(play, new LinearLayout.LayoutParams(dp(48), dp(48)));
        playbackText = text("", secondary, 13);
        playbackText.setGravity(Gravity.START | Gravity.CENTER_VERTICAL);
        controls.addView(playbackText, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));

        wave = new VoiceMarkTimeline(context, accent,
                ColorUtils.blendARGB(secondary, Theme.getColor(Theme.key_dialogBackground, resources), .20f), ink);
        wave.setContentDescription(label(R.string.HgVoiceMarkPosition));
        wave.setSaveEnabled(false);
        wave.setMax(endMs);
        wave.setProgress(cursorMs);
        wave.setWaveform(waveformBytes());
        content.addView(wave, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, wave.preferredHeight()));
        wave.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override public void onProgressChanged(SeekBar bar, int ms, boolean fromUser) {
                if (!fromUser) return;
                cursorMs = clamp(ms);
                updateTime();
                if (!trackingTouch) finishScrubbing();
            }
            @Override public void onStartTrackingTouch(SeekBar bar) {
                trackingTouch = true;
                gestureStartMs = cursorMs;
            }
            @Override public void onStopTrackingTouch(SeekBar bar) {
                trackingTouch = false;
                if (wave.isCancellingTouch()) {
                    cursorMs = gestureStartMs;
                    wave.setProgress(cursorMs);
                    updateTime();
                } else {
                    finishScrubbing();
                }
            }
        });

        wave.setLabelClickListener(id -> {
            for (VoiceBookmarkStore.Mark mark : marks) {
                if (mark.id().equals(id)) {
                    choose(mark, true);
                    break;
                }
            }
        });

        cursorText = text("", ink, 15);
        content.addView(cursorText);
        VoiceControlFlow adjustments = flow(content);
        Button back = button(R.string.HgVoiceEditorBack, accent, () -> nudge(-100));
        back.setContentDescription(back.getText());
        back.setText("−0.1 s");
        adjustments.addView(back);
        Button forward = button(R.string.HgVoiceEditorForward, accent, () -> nudge(100));
        forward.setContentDescription(forward.getText());
        forward.setText("+0.1 s");
        adjustments.addView(forward);
        atPlayback = button(R.string.HgVoiceEditorNow, accent, () -> {
            if (!valid() || !samePlayingVoice()) return;
            long actual = player.getProgressMs(message);
            if (actual < 0) return;
            cursorMs = clamp(actual);
            wave.setProgress(cursorMs);
            choose(null, false);
        });
        atPlayback.setContentDescription(label(R.string.HgVoiceEditorAtPlayback));
        adjustments.addView(atPlayback);
        name = new EditText(context);
        name.setSingleLine(true);
        name.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_CAP_SENTENCES);
        name.setFilters(new InputFilter[] { new InputFilter.LengthFilter(VoiceBookmarkStore.MAX_NAME) });
        name.setHint(label(R.string.HgVoiceMarkName));
        name.setTextColor(ink);
        name.setHintTextColor(secondary);
        name.setBackgroundTintList(ColorStateList.valueOf(accent));
        name.setMinHeight(dp(44));
        content.addView(name, fullWidth());
        cursorText.setLabelFor(name.getId() == View.NO_ID ? assignId(name) : name.getId());

        VoiceControlFlow actions = flow(content);
        save = button(R.string.Save, accent, this::save);
        actions.addView(save);
        remove = button(R.string.Delete, Theme.getColor(Theme.key_text_RedRegular, resources), this::remove);
        actions.addView(remove);
        actions.addView(button(R.string.Close, secondary, () -> dialog.dismiss()));
        error = text("", Theme.getColor(Theme.key_text_RedRegular, resources), 13);
        error.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
        error.setVisibility(View.GONE);
        content.addView(error);

        chips = new LinearLayout(context);
        chips.setOrientation(LinearLayout.VERTICAL);
        content.addView(chips, fullWidth());
        TextView local = text(label(R.string.HgVoiceMarksLocal), secondary, 12);
        local.setPadding(0, dp(4), 0, 0);
        content.addView(local, fullWidth());

        dialog = new BottomSheet.Builder(context, true, resources)
                .setTitle(VoiceBookmarks.menuLabel())
                .setTitleMultipleLines(true)
                .setApplyTopPadding(false)
                .setApplyBottomPadding(false)
                .setCustomView(scroll)
                .create();
        reload();
        updateTime();
        content.requestFocus();
        if (fragment.showDialog(dialog, ignored -> AndroidUtilities.cancelRunOnUIThread(ticker)) != null) ticker.run();
    }

    private static int assignId(View view) {
        int id = View.generateViewId();
        view.setId(id);
        return id;
    }

    private static LinearLayout.LayoutParams fullWidth() {
        return new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
    }

    private VoiceControlFlow flow(LinearLayout parent) {
        VoiceControlFlow row = new VoiceControlFlow(context);
        parent.addView(row, fullWidth());
        return row;
    }

    private TextView text(String value, int color, float size) {
        TextView view = new TextView(context);
        view.setText(value);
        view.setTextColor(color);
        view.setTextSize(size);
        return view;
    }

    private Button button(int title, int color, Runnable listener) {
        Button view = new Button(context, null, android.R.attr.borderlessButtonStyle);
        view.setAllCaps(false);
        view.setMinHeight(dp(44));
        view.setMinWidth(0);
        view.setMinimumWidth(0);
        view.setPaddingRelative(dp(8), dp(4), dp(8), dp(4));
        view.setText(label(title));
        view.setTextColor(color);
        view.setOnClickListener(v -> listener.run());
        return view;
    }

    private final Runnable ticker = new Runnable() {
        @Override public void run() {
            if (dialog == null || !dialog.isShowing()) return;
            if (!valid()) {
                dialog.dismiss();
                return;
            }
            boolean same = samePlayingVoice();
            boolean loading = same && player.isDownloadingCurrentMessage();
            boolean playing = same && !loading && !player.isMessagePaused();
            int progress = same && !loading ? (int) player.getProgressMs(message) : -1;
            wave.setPlaybackPosition(progress);
            String control = label(loading ? R.string.HgVoiceEditorLoading : playing ? R.string.HgVoiceEditorPause : R.string.HgVoiceEditorPlay);
            int icon = loading ? android.R.drawable.ic_popup_sync
                    : playing ? android.R.drawable.ic_media_pause : android.R.drawable.ic_media_play;
            if (icon != playIcon) {
                playIcon = icon;
                play.setImageResource(icon);
                play.setContentDescription(control);
            }
            play.setEnabled(!loading);
            atPlayback.setEnabled(progress >= 0);
            String position = (progress < 0 ? "—" : time(progress)) + " / " + time(endMs + 1L);
            if (!TextUtils.equals(position, playbackText.getText())) playbackText.setText(position);
            if (wave.getWidth() > 0) wave.setWaveform(waveformBytes());
            AndroidUtilities.runOnUIThread(this, playing || loading ? 150 : 350);
        }
    };

    private byte[] waveformBytes() {
        TLRPC.Document document = message.getDocument();
        if (document == null) return null;
        for (TLRPC.DocumentAttribute attribute : document.attributes) {
            if (attribute instanceof TLRPC.TL_documentAttributeAudio) return attribute.waveform;
        }
        return null;
    }

    private void nudge(int delta) {
        if (!valid()) return;
        cursorMs = clamp((long) cursorMs + delta);
        wave.setProgress(cursorMs);
        updateTime();
        finishScrubbing();
    }

    private void togglePlayback() {
        if (!valid()) return;
        if (samePlayingVoice() && !player.isMessagePaused() && player.getProgressMs(message) >= 0) {
            player.pauseMessage(message, false);
        } else if (!player.playVoiceBookmark(message, cursorMs)) {
            showError();
        }
        AndroidUtilities.cancelRunOnUIThread(ticker);
        ticker.run();
    }

    private void finishScrubbing() {
        if (!valid()) return;
        if (selected != null && selected.timeMs() != cursorMs) choose(null, false);
        if (samePlayingVoice() && !player.isDownloadingCurrentMessage()) player.seekToProgressMs(message, cursorMs);
    }

    private String draftKey() { return selected == null ? "" : selected.id(); }

    private void choose(VoiceBookmarkStore.Mark mark, boolean moveCursor) {
        if (!valid()) return;
        drafts.put(draftKey(), name.getText().toString());
        selected = mark;
        if (mark != null && moveCursor) {
            cursorMs = clamp(mark.timeMs());
            wave.setProgress(cursorMs);
            if (samePlayingVoice() && !player.isDownloadingCurrentMessage()) player.seekToProgressMs(message, cursorMs);
        }
        name.setText(drafts.getOrDefault(draftKey(), mark == null ? "" : mark.name()));
        name.setSelection(name.length());
        updateTime();
        updateMarks();
        error.setVisibility(View.GONE);
    }

    private void updateTime() {
        cursorText.setText(LocaleController.formatString(selected == null ? R.string.HgVoiceEditorAddAt
                : R.string.HgVoiceEditorEditAt, time(cursorMs)));
    }

    private void updateMarks() {
        wave.setMarks(marks, selected == null ? null : selected.id());
        chips.removeAllViews();
        int accent = Theme.getColor(Theme.key_dialogTextBlue2, resources);
        int ink = Theme.getColor(Theme.key_dialogTextBlack, resources);
        if (selected != null) {
            Button add = button(R.string.HgVoiceMarkAdd, accent, () -> choose(null, false));
            add.setGravity(Gravity.START | Gravity.CENTER_VERTICAL);
            chips.addView(add, fullWidth());
        }
        for (VoiceBookmarkStore.Mark mark : marks) {
            boolean active = selected != null && selected.id().equals(mark.id());
            Button chip = button(R.string.HgVoiceMarkName, active ? accent : ink, () -> choose(mark, true));
            chip.setText(time(mark.timeMs()) + " · " + mark.name());
            chip.setGravity(Gravity.START | Gravity.CENTER_VERTICAL);
            chip.setMaxLines(2);
            chip.setEllipsize(TextUtils.TruncateAt.END);
            chip.setSelected(active);
            if (active) chip.setBackgroundTintList(ColorStateList.valueOf(accent));
            chips.addView(chip, fullWidth());
        }
        remove.setVisibility(selected == null ? View.GONE : View.VISIBLE);
    }

    private void reload() {
        try {
            marks = new ArrayList<>(VoiceBookmarkStore.list(binding));
            marks.removeIf(mark -> mark.timeMs() < 0 || mark.timeMs() > endMs);
        } catch (Exception e) {
            FileLog.e(e);
            showError();
        }
        updateMarks();
    }

    private void save() {
        if (!valid()) return;
        String oldKey = draftKey();
        String title = name.getText().toString().trim();
        boolean ok = VoiceBookmarks.changeAtMs(binding, selected == null ? null : selected.id(), cursorMs,
                title.isEmpty() ? time(cursorMs) : title);
        if (!ok) {
            showError();
            return;
        }
        drafts.remove(oldKey);
        String writtenName = title.isEmpty() ? time(cursorMs) : title;
        reload();
        if (selected == null) {
            for (VoiceBookmarkStore.Mark mark : marks) {
                if (mark.timeMs() == cursorMs && mark.name().equals(writtenName)) selected = mark;
            }
        } else {
            for (VoiceBookmarkStore.Mark mark : marks) {
                if (mark.id().equals(oldKey)) selected = mark;
            }
        }
        if (selected != null) name.setText(selected.name());
        updateMarks();
        updateTime();
        error.setVisibility(View.GONE);
    }

    private void remove() {
        if (selected == null || !valid()) return;
        if (!VoiceBookmarks.changeAtMs(binding, selected.id(), selected.timeMs(), null)) {
            showError();
            return;
        }
        drafts.remove(selected.id());
        selected = null;
        name.setText(drafts.getOrDefault("", ""));
        reload();
        updateTime();
        error.setVisibility(View.GONE);
    }

    private void showError() {
        if (error == null) return;
        error.setText(label(R.string.HgVoiceMarkFailed));
        error.setVisibility(View.VISIBLE);
    }

    static String time(long millis) {
        long seconds = millis / 1000;
        return String.format(Locale.ROOT, "%d:%02d.%03d", seconds / 60, seconds % 60, millis % 1000);
    }
}
