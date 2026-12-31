package com.exteragram.messenger.player.ui;

import static org.telegram.messenger.LocaleController.getString;

import android.content.Context;
import android.text.TextUtils;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.MotionEvent;
import android.widget.FrameLayout;
import android.widget.TextView;

import com.exteragram.messenger.player.PlayerColors;

import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.MediaController;
import org.telegram.messenger.MessageObject;
import org.telegram.messenger.R;
import org.telegram.ui.Components.LayoutHelper;

import androidx.core.graphics.ColorUtils;

/** The real player's transport, without creating a second MusicPlayerSheet or starting a player. */
final class PlayerPreviewTransport extends FrameLayout {
    static final int HEIGHT_DP = 232;
    static final int COVER_DP = 72;
    static final int COVER_LEFT_DP = 28;
    static final int COVER_TOP_DP = 20;
    private static final int DEMO_DURATION = 210;
    private static final int DEMO_POSITION = 75;

    private final TextView title;
    private final TextView artist;
    private final TextView elapsed;
    private final TextView duration;
    private final WavySeekBar seek;
    private final PlayerControlsView controls;
    private MessageObject track;
    private MessageObject gestureTrack;
    private int displayedTime = -1;
    private int total;

    PlayerPreviewTransport(Context context) {
        super(context);
        int start = COVER_LEFT_DP + COVER_DP + 14;
        title = label(18, true, Gravity.LEFT, start, 31, 28, 27);
        artist = label(14, false, Gravity.LEFT, start, 58, 28, 25);
        elapsed = label(12, false, Gravity.LEFT, 28, 120, 28, 20);
        duration = label(12, false, Gravity.RIGHT, 28, 120, 28, 20);
        elapsed.setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
        duration.setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);

        seek = new WavySeekBar(context);
        seek.setDelegate(new WavySeekBar.Delegate() {
            @Override
            public void onSeek(float progress) {
                if (isCurrent() && total > 0 && !MediaController.getInstance().isDownloadingCurrentMessage()) {
                    MediaController.getInstance().seekToProgress(track, progress);
                    displayTime(Math.round(total * progress));
                }
            }

            @Override
            public CharSequence getTimeLabel(float progress) {
                return AndroidUtilities.formatShortDuration(Math.round(total * progress));
            }

            @Override
            public CharSequence getAccessibilityValue() {
                return elapsed.getText() + " / " + duration.getText();
            }
        });
        addView(seek, LayoutHelper.createFrame(LayoutHelper.MATCH_PARENT, 72, Gravity.TOP, 28, 56, 28, 0));

        controls = new PlayerControlsView(context);
        controls.setDelegate(new PlayerControlsView.Delegate() {
            @Override
            public void onPrevious() {
                if (isCurrent()) MediaController.getInstance().playPreviousMessage();
            }

            @Override
            public void onPlayPause() {
                final MediaController controller = MediaController.getInstance();
                if (!isCurrent() || controller.isDownloadingCurrentMessage()) return;
                if (controller.isMessagePaused()) {
                    controller.playMessage(track);
                } else {
                    controller.pauseMessage(track);
                }
            }

            @Override
            public void onNext() {
                if (isCurrent()) MediaController.getInstance().playNextMessage();
            }

            @Override
            public void onHold(int direction, boolean start) {
                if (start && isCurrent() && total > 0 && !MediaController.getInstance().isDownloadingCurrentMessage()) {
                    float position = Math.max(0f, Math.min(1f, track.audioProgress + direction * 10f / total));
                    MediaController.getInstance().seekToProgress(track, position);
                }
            }
        });
        addView(controls, LayoutHelper.createFrame(LayoutHelper.MATCH_PARENT, PlayerControlsView.getHeightDp(),
                Gravity.TOP, 16, 144, 16, 0));
    }

    private TextView label(int size, boolean bold, int gravity, int left, int top, int right, int height) {
        TextView label = new TextView(getContext());
        label.setTextSize(TypedValue.COMPLEX_UNIT_DIP, size);
        label.setTypeface(bold ? AndroidUtilities.bold() : AndroidUtilities.regular());
        label.setIncludeFontPadding(false);
        label.setSingleLine(true);
        label.setEllipsize(TextUtils.TruncateAt.END);
        label.setGravity(gravity | Gravity.CENTER_VERTICAL);
        addView(label, LayoutHelper.createFrame(LayoutHelper.MATCH_PARENT, height, Gravity.TOP, left, top, right, 0));
        return label;
    }

    private boolean isCurrent() {
        return track != null && isShown() && track == MediaController.getInstance().getPlayingMessageObject()
                && (gestureTrack == null || gestureTrack == track);
    }

    @Override
    public boolean dispatchTouchEvent(MotionEvent event) {
        int action = event.getActionMasked();
        if (action == MotionEvent.ACTION_DOWN) {
            gestureTrack = track;
            if (track == null) return false; // The sample is visual only, never control a voice message.
        }
        if (action == MotionEvent.ACTION_CANCEL || gestureTrack != track) {
            seek.abortDrag();
        }
        boolean handled = super.dispatchTouchEvent(event);
        if (!handled || action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL) {
            gestureTrack = null;
        }
        return handled;
    }

    void bind(MessageObject message, PlayerColors colors, boolean playing) {
        final boolean changed = track != message;
        if (changed) {
            seek.abortDrag();
            track = message;
        }
        final boolean live = track != null;
        final MediaController mc = MediaController.getInstance();
        final boolean loading = live && mc.isDownloadingCurrentMessage();
        title.setText(live ? track.getMusicTitle() : getString(R.string.OEPlayerPreviewTitle));
        artist.setText(live ? track.getMusicAuthor() : getString(R.string.OEPlayerPreviewArtist));
        title.setTextColor(colors.text);
        artist.setTextColor(colors.textSecondary);
        elapsed.setTextColor(colors.textSecondary);
        duration.setTextColor(colors.textSecondary);
        total = live ? Math.max(0, (int) track.getDuration()) : DEMO_DURATION;
        duration.setText(total == 0 ? "-:--" : AndroidUtilities.formatShortDuration(total));
        seek.setEnabled(live && total > 0);
        seek.setColors(colors.wave, colors.track, colors.buffer, ColorUtils.setAlphaComponent(colors.text, 0xF0), colors.background);
        seek.setLoading(loading, 0f);
        seek.setPlaying(playing && !loading, mc.getPlaybackSpeed(true), !changed);
        controls.setColors(colors.tonal, colors.onTonal, colors.accent, colors.onAccent);
        controls.setLoading(loading);
        controls.setPlayEnabled(live && !loading);
        controls.setPlaying(playing && !loading, !changed);
        controls.setImportantForAccessibility(live ? IMPORTANT_FOR_ACCESSIBILITY_YES : IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS);
        updateProgress(!changed);
    }

    void updateProgress(boolean animated) {
        if (seek.isDragging()) return;
        seek.setProgress(track != null ? track.audioProgress : (float) DEMO_POSITION / DEMO_DURATION, animated);
        seek.setBufferedProgress(track != null ? track.bufferedProgress : 0f);
        displayTime(track != null ? Math.max(0, track.audioProgressSec) : DEMO_POSITION);
    }

    private void displayTime(int seconds) {
        if (displayedTime != seconds) {
            displayedTime = seconds;
            elapsed.setText(AndroidUtilities.formatShortDuration(seconds));
        }
    }

    @Override
    protected void onDetachedFromWindow() {
        gestureTrack = null;
        super.onDetachedFromWindow();
    }

    void recycle() {
        controls.recycle();
    }
}
