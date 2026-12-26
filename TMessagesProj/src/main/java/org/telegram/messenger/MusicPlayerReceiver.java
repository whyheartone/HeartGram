/*
 * This is the source code of Telegram for Android v. 5.x.x.
 * It is licensed under GNU GPL v. 2 or later.
 * You should have received a copy of the license in this archive (see LICENSE).
 *
 * Copyright Nikolai Kudashov, 2013-2018.
 */

package org.telegram.messenger;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.view.KeyEvent;

public class MusicPlayerReceiver extends BroadcastReceiver {

    static boolean handleTrackButton(Intent intent) {
        if (intent == null || !Intent.ACTION_MEDIA_BUTTON.equals(intent.getAction())) return false;
        KeyEvent key = intent.getParcelableExtra(Intent.EXTRA_KEY_EVENT);
        if (key == null || (key.getKeyCode() != KeyEvent.KEYCODE_MEDIA_NEXT
                && key.getKeyCode() != KeyEvent.KEYCODE_MEDIA_PREVIOUS)) return false;
        MediaController player = MediaController.getInstance();
        MessageObject track = player.getPlayingMessageObject();
        if (track == null || !track.isMusic()) return false;
        if (key.getAction() == KeyEvent.ACTION_DOWN && key.getRepeatCount() == 0) {
            if (key.getKeyCode() == KeyEvent.KEYCODE_MEDIA_NEXT) player.playNextMessage();
            else player.playPreviousMessage();
        }
        return true;
    }

    @Override
    public void onReceive(Context context, Intent intent) {
        if (intent == null || intent.getAction() == null) return;
        if (handleTrackButton(intent)) return;
        if (intent.getAction().equals(Intent.ACTION_MEDIA_BUTTON)) {
            if (intent.getExtras() == null) {
                return;
            }
            KeyEvent keyEvent = (KeyEvent) intent.getExtras().get(Intent.EXTRA_KEY_EVENT);
            if (keyEvent == null) {
                return;
            }
            if (keyEvent.getAction() != KeyEvent.ACTION_DOWN || keyEvent.getRepeatCount() != 0)
                return;

            switch (keyEvent.getKeyCode()) {
                case KeyEvent.KEYCODE_HEADSETHOOK:
                case KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE:
                    if (MediaController.getInstance().getPlayingMessageObject() == null || MediaController.getInstance().isMessagePaused()) {
                        TelegramMediaSession.playFromControls();
                    } else {
                        MediaController.getInstance().pauseMessage(MediaController.getInstance().getPlayingMessageObject());
                    }
                    break;
                case KeyEvent.KEYCODE_MEDIA_PLAY:
                    TelegramMediaSession.playFromControls();
                    break;
                case KeyEvent.KEYCODE_MEDIA_STOP:
                case KeyEvent.KEYCODE_MEDIA_PAUSE:
                    TelegramMediaSession.cancelResume();
                    MediaController.getInstance().pauseMessage(MediaController.getInstance().getPlayingMessageObject());
                    break;
                case KeyEvent.KEYCODE_MEDIA_NEXT:
                    MediaController.getInstance().playNextMessage();
                    break;
                case KeyEvent.KEYCODE_MEDIA_PREVIOUS:
                    MediaController.getInstance().playPreviousMessage();
                    break;
            }
        } else {
            switch (intent.getAction()) {
                case MusicPlayerService.NOTIFY_PLAY:
                    TelegramMediaSession.playFromControls();
                    break;
                case MusicPlayerService.NOTIFY_PAUSE:
                case android.media.AudioManager.ACTION_AUDIO_BECOMING_NOISY:
                    TelegramMediaSession.cancelResume();
                    MediaController.getInstance().pauseMessage(MediaController.getInstance().getPlayingMessageObject());
                    break;
                case MusicPlayerService.NOTIFY_NEXT:
                    MediaController.getInstance().playNextMessage();
                    break;
                case MusicPlayerService.NOTIFY_CLOSE:
                    TelegramMediaSession.cancelResume();
                    MediaController.getInstance().cleanupPlayer(true, true);
                    break;
                case MusicPlayerService.NOTIFY_PREVIOUS:
                    MediaController.getInstance().playPreviousMessage();
                    break;
                case MusicPlayerService.NOTIFY_REPEAT:
                    SharedConfig.setRepeatMode((SharedConfig.repeatMode + 1) % 3);
                    break;
                case MusicPlayerService.NOTIFY_SHUFFLE:
                    if (SharedConfig.shuffleMusic) {
                        MediaController.getInstance().setPlaybackOrderType(0);
                    } else {
                        MediaController.getInstance().setPlaybackOrderType(2);
                    }
                    break;
            }
        }
    }
}
