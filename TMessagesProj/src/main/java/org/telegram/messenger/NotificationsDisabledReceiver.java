/*
 * This is the source code of Telegram for Android v. 5.x.x.
 * It is licensed under GNU GPL v. 2 or later.
 * You should have received a copy of the license in this archive (see LICENSE).
 *
 * Copyright Nikolai Kudashov, 2013-2018.
 */

package org.telegram.messenger;

import static android.app.NotificationManager.EXTRA_BLOCKED_STATE;
import static android.app.NotificationManager.EXTRA_NOTIFICATION_CHANNEL_ID;

import android.annotation.TargetApi;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.os.SystemClock;
import android.text.TextUtils;

@TargetApi(28)
public class NotificationsDisabledReceiver extends BroadcastReceiver {

    @Override
    public void onReceive(Context context, Intent intent) {
        if (intent == null || !"android.app.action.NOTIFICATION_CHANNEL_BLOCK_STATE_CHANGED".equals(intent.getAction())
                || !intent.hasExtra(EXTRA_BLOCKED_STATE)) return;
        String channelId = intent.getStringExtra(EXTRA_NOTIFICATION_CHANNEL_ID);
        boolean blocked = intent.getBooleanExtra(EXTRA_BLOCKED_STATE, false);
        if (TextUtils.isEmpty(channelId) || channelId.contains("_ia_")) return;
        int delimiter = channelId.indexOf("channel_");
        if (delimiter <= 0) return;
        int account;
        try {
            account = Integer.parseInt(channelId.substring(0, delimiter));
        } catch (NumberFormatException ignored) {
            return;
        }
        if (account < 0 || account >= UserConfig.MAX_ACCOUNT_COUNT) return;
        ApplicationLoader.postInitApplication();
        if (!UserConfig.isValidAccount(account)) return;
        AccountInstance instance = AccountInstance.getInstance(account);
        NotificationsController controller = instance.getNotificationsController();
        if (SystemClock.elapsedRealtime() - controller.lastNotificationChannelCreateTime <= 1000) return;
        SharedPreferences preferences = instance.getNotificationsSettings();

        String tail = channelId.substring(delimiter + "channel_".length());
        int end = tail.lastIndexOf('_');
        if (end <= 0) return;
        String channelKey = tail.substring(0, end);
        int type;
        switch (channelKey.split("_", 2)[0]) {
            case "channels": type = NotificationsController.TYPE_CHANNEL; break;
            case "groups": type = NotificationsController.TYPE_GROUP; break;
            case "private": type = NotificationsController.TYPE_PRIVATE; break;
            case "stories": type = NotificationsController.TYPE_STORIES; break;
            default: type = -1;
        }
        if (type >= 0) {
            // New default channels include the sound hash in their preference key.
            if (!channelId.equals(preferences.getString(channelKey, null))) return;
            if (type == NotificationsController.TYPE_STORIES) {
                preferences.edit().putBoolean("EnableAllStories", !blocked).apply();
            } else {
                preferences.edit().putInt(NotificationsController.getGlobalNotificationsKey(type),
                        blocked ? Integer.MAX_VALUE : 0).apply();
            }
            controller.updateServerNotificationsSettings(type);
        } else {
            // A dialog channel ID omits its topic. Resolve only the key still pointing
            // to this exact ID; never apply stale or in-app channel events to the chat.
            long dialogId;
            try {
                dialogId = Long.parseLong(channelKey);
            } catch (NumberFormatException ignored) {
                return;
            }
            if (dialogId == 0) return;
            long topicId = findTopic(preferences.getAll(), dialogId, channelId);
            if (topicId < 0) return;
            String key = NotificationsController.getSharedPrefKey(dialogId, topicId);
            SharedPreferences.Editor editor = preferences.edit().putInt("notify2_" + key, blocked ? 2 : 0);
            if (!blocked) editor.remove("notifyuntil_" + key);
            editor.apply();
            controller.updateServerNotificationsSettings(dialogId, topicId, true);
        }
        instance.getConnectionsManager().resumeNetworkMaybe();
    }

    static long findTopic(java.util.Map<String, ?> settings, long dialogId, String channelId) {
        String base = "org.telegram.key" + dialogId;
        if (channelId.equals(settings.get(base))) return 0;
        for (java.util.Map.Entry<String, ?> entry : settings.entrySet()) {
            if (!channelId.equals(entry.getValue())) continue;
            String key = entry.getKey();
            String topic;
            if (key.startsWith(base + "_")) {
                int start = base.length() + 1;
                int end = key.indexOf('_', start);
                if (end <= start) continue;
                topic = key.substring(start, end);
            } else if (key.startsWith(base + ".topic")) {
                topic = key.substring(base.length() + ".topic".length());
            } else {
                continue;
            }
            try {
                return Long.parseLong(topic);
            } catch (NumberFormatException ignored) {
                return -1;
            }
        }
        return -1;
    }
}
