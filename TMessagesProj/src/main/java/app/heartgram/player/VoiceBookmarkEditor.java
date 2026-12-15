package app.heartgram.player;

import android.content.Context;
import android.content.res.ColorStateList;
import android.text.InputFilter;
import android.text.InputType;
import android.text.SpannableString;
import android.text.TextUtils;
import android.text.style.ForegroundColorSpan;
import android.view.inputmethod.EditorInfo;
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
import androidx.core.view.ViewCompat;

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
import org.telegram.ui.Components.PlayPauseDrawable;

/** Inline editor using the normal player. Opening and selecting never starts a download or playback. */
final class VoiceBookmarkEditor {
    private final BaseFragment fragment;
    private final MessageObject message;
    private final VoiceBookmarkStore.Scope binding;
    private final Context context;
    private final Theme.ResourcesProvider resources;
    private final MediaController player;
    private final int endMs;
    private record Draft(int ms, String text) {}
    private final HashMap<String, Draft> drafts = new HashMap<>();

    private BottomSheet dialog;
    private VoiceMarkTimeline wave;
    private LinearLayout chips;
    private TextView cursorText, playbackText, error;
    private ImageButton play, remove, add;
    private PlayPauseDrawable playPause;
    private Button atPlayback;
    private int playIcon, lastAction, shownSecond = -1;
    private String durationText;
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

        int background = Theme.getColor(Theme.key_dialogBackground, resources);
        int fill = Theme.getColor(Theme.key_featuredStickers_addButton, resources);
        int onFill = Theme.getColor(Theme.key_featuredStickers_buttonText, resources);
        int press = Theme.getColor(Theme.key_featuredStickers_addButtonPressed, resources);
        int surface = ColorUtils.blendARGB(background, accent, .08f);
        int red = Theme.getColor(Theme.key_text_RedRegular, resources);
        durationText = clock(endMs + 1L);

        ScrollView scroll = new ScrollView(context);
        ViewCompat.setAccessibilityPaneTitle(scroll, VoiceBookmarks.menuLabel());
        scroll.setFillViewport(false);
        scroll.setNestedScrollingEnabled(true);
        LinearLayout content = new LinearLayout(context);
        content.setOrientation(LinearLayout.VERTICAL);
        content.setPadding(dp(16), dp(12), dp(16), dp(12));
        content.setFocusableInTouchMode(true);
        scroll.addView(content);

        LinearLayout transport = new LinearLayout(context);
        transport.setOrientation(LinearLayout.VERTICAL);
        transport.setBackground(Theme.createRoundRectDrawable(dp(18), surface));
        transport.setPadding(0, dp(10), 0, 0);
        content.addView(transport, fullWidth());
        LinearLayout controls = row(transport);
        controls.setPaddingRelative(dp(12), 0, dp(4), 0);
        play = icon(R.drawable.ic_play, label(R.string.HgVoiceEditorPlay), onFill, this::togglePlayback);
        play.setBackground(Theme.createSimpleSelectorCircleDrawable(dp(48), fill, press));
        playPause = new PlayPauseDrawable(26);
        playPause.setColor(onFill);
        playPause.setParent(play);
        controls.addView(play, square());
        LinearLayout info = new LinearLayout(context);
        info.setPaddingRelative(dp(12), 0, dp(4), 0);
        info.setOrientation(LinearLayout.VERTICAL);
        controls.addView(info, flex());
        TextView title = text(label(R.string.HgVoiceEditorTitle), ink, 17);
        title.setTypeface(AndroidUtilities.bold());
        ViewCompat.setAccessibilityHeading(title, true);
        info.addView(title, fullWidth());
        playbackText = text("", secondary, 13);
        playbackText.setTextDirection(View.TEXT_DIRECTION_LTR);
        playbackText.setGravity(Gravity.START | Gravity.CENTER_VERTICAL);
        info.addView(playbackText, fullWidth());
        controls.addView(icon(R.drawable.msg_close, label(R.string.Close), secondary, () -> dialog.dismiss()), square());

        wave = new VoiceMarkTimeline(context, accent, ColorUtils.blendARGB(secondary, surface, .35f), ink, surface);
        wave.setContentDescription(label(R.string.HgVoiceMarkPosition));
        wave.setSaveEnabled(false);
        wave.setMax(endMs);
        wave.setProgress(cursorMs);
        wave.setWaveform(waveformBytes());
        transport.addView(wave, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, wave.preferredHeight()));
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
                    choose(mark);
                    break;
                }
            }
        });

        VoiceControlFlow adjustments = flow(content);
        adjustments.setPadding(0, dp(8), 0, 0);
        Button back = button(R.string.HgVoiceEditorBackShort, accent, () -> nudge(-100));
        back.setContentDescription(label(R.string.HgVoiceEditorBack));
        adjustments.addView(back);
        Button forward = button(R.string.HgVoiceEditorForwardShort, accent, () -> nudge(100));
        forward.setContentDescription(label(R.string.HgVoiceEditorForward));
        adjustments.addView(forward);
        atPlayback = button(R.string.HgVoiceEditorNow, accent, this::usePlaybackPosition);
        atPlayback.setContentDescription(label(R.string.HgVoiceEditorAtPlayback));
        adjustments.addView(atPlayback);

        LinearLayout heading = row(content);
        heading.setMinimumHeight(dp(44));
        cursorText = text("", ink, 15);
        heading.addView(cursorText, flex());
        add = icon(R.drawable.msg_add, label(R.string.HgVoiceMarkAdd), accent, () -> choose(null));
        remove = icon(R.drawable.msg_delete, label(R.string.Delete), red, this::remove);
        heading.addView(add, square());
        heading.addView(remove, square());

        LinearLayout input = row(content);
        name = new EditText(context);
        name.setId(View.generateViewId());
        name.setSaveEnabled(false);
        name.setSingleLine(true);
        name.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_CAP_SENTENCES);
        name.setImeOptions(EditorInfo.IME_ACTION_DONE | EditorInfo.IME_FLAG_NO_EXTRACT_UI
                | EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING);
        name.setOnEditorActionListener((v, action, event) -> {
            if (action != EditorInfo.IME_ACTION_DONE) return false;
            save();
            return true;
        });
        name.setFilters(new InputFilter[] { new InputFilter.LengthFilter(VoiceBookmarkStore.MAX_NAME) });
        name.setHint(label(R.string.HgVoiceMarkName));
        name.setTextSize(16);
        name.setTextColor(ink);
        name.setHintTextColor(secondary);
        name.setBackground(Theme.createRoundRectDrawable(dp(14), ColorUtils.blendARGB(background, ink, .065f)));
        name.setPaddingRelative(dp(14), dp(6), dp(14), dp(6));
        name.setMinHeight(dp(48));
        LinearLayout.LayoutParams field = flex();
        field.setMarginEnd(dp(8));
        input.addView(name, field);
        cursorText.setLabelFor(name.getId());
        ImageButton save = icon(R.drawable.ic_ab_done, label(R.string.Save), onFill, this::save);
        save.setBackground(Theme.createSimpleSelectorCircleDrawable(dp(48), fill, press));
        input.addView(save, square());
        error = text("", red, 13);
        error.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
        error.setVisibility(View.GONE);
        content.addView(error);

        chips = new LinearLayout(context);
        chips.setOrientation(LinearLayout.VERTICAL);
        chips.setPadding(0, dp(8), 0, 0);
        content.addView(chips, fullWidth());
        TextView local = text(label(R.string.HgVoiceMarksLocal), secondary, 12);
        local.setPadding(0, dp(4), 0, 0);
        content.addView(local, fullWidth());

        dialog = new BottomSheet.Builder(context, true, resources)
                .setApplyTopPadding(false)
                .setApplyBottomPadding(false)
                .setCustomView(scroll)
                .create();
        reload();
        updateMarks();
        updateTime();
        content.requestFocus();
        if (fragment.showDialog(dialog, ignored -> AndroidUtilities.cancelRunOnUIThread(ticker)) != null) ticker.run();
    }

    private static LinearLayout.LayoutParams square() {
        return new LinearLayout.LayoutParams(dp(48), dp(48));
    }

    private static LinearLayout.LayoutParams flex() {
        return new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
    }

    private LinearLayout row(LinearLayout parent) {
        LinearLayout row = new LinearLayout(context);
        row.setGravity(Gravity.CENTER_VERTICAL);
        parent.addView(row, fullWidth());
        return row;
    }

    private ImageButton icon(int drawable, String description, int color, Runnable listener) {
        ImageButton view = new ImageButton(context, null, android.R.attr.borderlessButtonStyle);
        view.setImageResource(drawable);
        view.setImageTintList(ColorStateList.valueOf(color));
        view.setBackground(Theme.createSimpleSelectorCircleDrawable(dp(48), 0, ColorUtils.setAlphaComponent(color, 32)));
        view.setPadding(0, 0, 0, 0);
        view.setContentDescription(description);
        if (android.os.Build.VERSION.SDK_INT >= 26) view.setTooltipText(description);
        view.setOnClickListener(v -> listener.run());
        return view;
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
        view.setTextSize(14);
        view.setMinHeight(dp(48));
        view.setMinWidth(dp(48));
        view.setBackground(Theme.createSimpleSelectorRoundRectDrawable(dp(16),
                ColorUtils.setAlphaComponent(color, 20), ColorUtils.setAlphaComponent(color, 48)));
        view.setPaddingRelative(dp(13), dp(4), dp(13), dp(4));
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
            int icon = loading ? android.R.drawable.ic_popup_sync
                    : playing ? android.R.drawable.ic_media_pause : android.R.drawable.ic_media_play;
            if (icon != playIcon) {
                if (!loading && Theme.playPauseAnimator != null) {
                    playPause.setPause(playing, playIcon != 0 && play.getDrawable() == playPause);
                    if (play.getDrawable() != playPause) play.setImageDrawable(playPause);
                } else {
                    play.setImageResource(icon);
                }
                playIcon = icon;
            }
            int action = loading ? R.string.HgVoiceEditorLoading : playing ? R.string.HgVoiceEditorPause
                    : progress >= 0 ? R.string.HgVoiceEditorResume : R.string.HgVoiceEditorPlay;
            if (action != lastAction) {
                lastAction = action;
                String description = label(action);
                play.setContentDescription(description);
                if (android.os.Build.VERSION.SDK_INT >= 26) play.setTooltipText(description);
                play.setEnabled(!loading);
                play.setAlpha(loading ? .6f : 1f);
            }
            // Position can become available one tick after the play state changes.
            if (atPlayback.isEnabled() != (progress >= 0)) {
                atPlayback.setEnabled(progress >= 0);
                atPlayback.setAlpha(progress >= 0 ? 1f : .45f);
            }
            // Don't re-measure the sheet on every player tick. The edit cursor keeps millisecond precision.
            int second = loading ? -2 : (progress < 0 ? cursorMs : progress) / 1000;
            if (second != shownSecond) {
                shownSecond = second;
                playbackText.setText(loading ? label(R.string.HgVoiceEditorLoading)
                        : clock(second * 1000L) + " / " + durationText);
            }
            if (wave.needsWaveform()) wave.setWaveform(waveformBytes());
            // Short clips need a faster playhead. Keep long, streaming and paused voices inexpensive.
            AndroidUtilities.runOnUIThread(this, playing ? (endMs < 30000 ? 66 : 125) : loading ? 200 : 350);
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

    private void usePlaybackPosition() {
        if (!valid() || !samePlayingVoice() || player.isDownloadingCurrentMessage()) return;
        long actual = player.getProgressMs(message);
        if (actual < 0) return;
        cursorMs = clamp(actual);
        wave.setProgress(cursorMs);
        updateTime();
    }

    private void togglePlayback() {
        if (!valid()) return;
        boolean same = samePlayingVoice();
        if (same && player.isDownloadingCurrentMessage()) return;
        if (same && player.getProgressMs(message) >= 0) {
            // Resume the player's real position. A bookmark draft may be much earlier in the voice.
            if (player.isMessagePaused()) {
                if (!player.playMessage(message)) showError();
            } else {
                player.pauseMessage(message, false);
            }
        } else if (!player.playVoiceBookmark(message, cursorMs)) {
            showError();
        }
        AndroidUtilities.cancelRunOnUIThread(ticker);
        ticker.run();
    }

    private void playFrom(VoiceBookmarkStore.Mark mark) {
        if (!valid() || samePlayingVoice() && player.isDownloadingCurrentMessage()) return;
        // The small play button auditions a saved point without replacing the draft in the editor.
        if (!player.playVoiceBookmark(message, mark.timeMs())) showError();
        AndroidUtilities.cancelRunOnUIThread(ticker);
        ticker.run();
    }

    private void finishScrubbing() {
        if (!valid()) return;
        // Retiming must update the original ID on Save, never switch silently into Add mode.
        if (samePlayingVoice() && !player.isDownloadingCurrentMessage()) player.seekToProgressMs(message, cursorMs);
    }

    private String draftKey() { return selected == null ? "" : selected.id(); }

    private void choose(VoiceBookmarkStore.Mark mark) {
        if (!valid()) return;
        String oldText = name.getText().toString();
        if (selected != null || !oldText.isEmpty()) drafts.put(draftKey(), new Draft(cursorMs, oldText));
        else drafts.remove(draftKey());
        selected = mark;
        Draft draft = drafts.get(draftKey());
        if (draft != null) {
            cursorMs = draft.ms();
        } else if (mark != null) {
            cursorMs = clamp(mark.timeMs());
        } else if (samePlayingVoice() && !player.isDownloadingCurrentMessage()) {
            long actual = player.getProgressMs(message);
            if (actual >= 0) cursorMs = clamp(actual);
        }
        wave.setProgress(cursorMs);
        if (mark != null) finishScrubbing();
        name.setText(draft != null ? draft.text() : mark == null ? "" : mark.name());
        name.setSelection(name.length());
        updateTime();
        updateMarks();
        error.setVisibility(View.GONE);
        // Selecting a row near the bottom of a long list must reveal the inline editor above the IME.
        name.post(() -> {
            if (name.isAttachedToWindow()) {
                name.requestRectangleOnScreen(new android.graphics.Rect(0, -dp(48), name.getWidth(), name.getHeight()));
            }
        });
    }

    private void updateTime() {
        String position = time(cursorMs);
        cursorText.setText(LocaleController.formatString(selected == null ? R.string.HgVoiceEditorAddAt
                : R.string.HgVoiceEditorEditAt, position));
        if (android.os.Build.VERSION.SDK_INT >= 30) wave.setStateDescription(position);
    }

    private void updateMarks() {
        wave.setMarks(marks, selected == null ? null : selected.id());
        chips.removeAllViews();
        int accent = Theme.getColor(Theme.key_dialogTextBlue2, resources);
        int ink = Theme.getColor(Theme.key_dialogTextBlack, resources);
        for (VoiceBookmarkStore.Mark mark : marks) {
            boolean active = selected != null && selected.id().equals(mark.id());
            LinearLayout chip = new LinearLayout(context);
            chip.setGravity(Gravity.CENTER_VERTICAL);
            chip.setBackground(Theme.createRoundRectDrawable(dp(14),
                    active ? ColorUtils.setAlphaComponent(accent, 24) : 0));
            String timestamp = time(mark.timeMs());
            chip.addView(icon(R.drawable.ic_play, label(R.string.HgVoiceMarkPlay) + " " + timestamp
                    + " · " + mark.name(), accent, () -> playFrom(mark)), square());
            TextView detail = text("", ink, 15);
            SpannableString caption = new SpannableString(timestamp + "   " + mark.name());
            caption.setSpan(new ForegroundColorSpan(accent), 0, timestamp.length(), 0);
            detail.setText(caption);
            detail.setGravity(Gravity.START | Gravity.CENTER_VERTICAL);
            detail.setPaddingRelative(dp(4), dp(6), dp(8), dp(6));
            detail.setMinHeight(dp(48));
            detail.setMaxLines(2);
            detail.setEllipsize(TextUtils.TruncateAt.END);
            detail.setSelected(active);
            detail.setBackground(Theme.createSimpleSelectorRoundRectDrawable(dp(14), 0, ColorUtils.setAlphaComponent(accent, 32)));
            detail.setOnClickListener(v -> choose(mark));
            chip.addView(detail, flex());
            chips.addView(chip, fullWidth());
        }
        remove.setVisibility(selected == null ? View.GONE : View.VISIBLE);
        add.setVisibility(selected == null ? View.GONE : View.VISIBLE);
    }

    private void reload() {
        try {
            marks = new ArrayList<>(VoiceBookmarkStore.list(binding));
            marks.removeIf(mark -> mark.timeMs() < 0 || mark.timeMs() > endMs);
        } catch (Exception e) {
            FileLog.e(e);
            showError();
        }
    }

    private void save() {
        if (!valid()) return;
        String oldKey = draftKey();
        String title = name.getText().toString().trim();
        if (title.isEmpty() || selected != null && title.equals(time(selected.timeMs()))) title = time(cursorMs);
        if (!VoiceBookmarks.changeAtMs(binding, selected == null ? null : selected.id(), cursorMs, title)) {
            showError();
            return;
        }
        drafts.remove(oldKey);
        error.setVisibility(View.GONE);
        reload();
        selected = null;
        for (VoiceBookmarkStore.Mark mark : marks) {
            if (oldKey.isEmpty() ? mark.timeMs() == cursorMs && mark.name().equals(title) : mark.id().equals(oldKey)) {
                selected = mark;
            }
        }
        if (selected != null) {
            name.setText(selected.name());
            name.setSelection(name.length());
        }
        AndroidUtilities.hideKeyboard(name);
        name.clearFocus();
        updateMarks();
        updateTime();
    }

    private void remove() {
        if (selected == null || !valid()) return;
        if (!VoiceBookmarks.changeAtMs(binding, selected.id(), selected.timeMs(), null)) {
            showError();
            return;
        }
        drafts.remove(selected.id());
        selected = null;
        Draft draft = drafts.get("");
        name.setText(draft == null ? "" : draft.text());
        name.setSelection(name.length());
        if (draft != null) {
            cursorMs = draft.ms();
            wave.setProgress(cursorMs);
        }
        error.setVisibility(View.GONE);
        reload();
        updateMarks();
        updateTime();
    }

    private void showError() {
        if (error == null) return;
        error.setText(label(R.string.HgVoiceMarkFailed));
        error.setVisibility(View.VISIBLE);
    }

    private static String clock(long millis) {
        return String.format(Locale.ROOT, "%d:%02d", millis / 60000, millis / 1000 % 60);
    }

    static String time(long millis) {
        long seconds = millis / 1000;
        return String.format(Locale.ROOT, "%d:%02d.%03d", seconds / 60, seconds % 60, millis % 1000);
    }
}
