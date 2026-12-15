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

public class AppStartReceiver extends BroadcastReceiver {

    public void onReceive(Context context, Intent intent) {
        final String action = intent == null ? null : intent.getAction();
        if (Intent.ACTION_BOOT_COMPLETED.equals(action)) {
            AndroidUtilities.runOnUIThread(() -> {
                SharedConfig.loadConfig();
                if (SharedConfig.passcodeHash.length() > 0) {
                    SharedConfig.appLocked = true;
                    SharedConfig.saveConfig();
                }
                ApplicationLoader.postInitApplication();
                ApplicationLoader.startPushService();
            });
        } else if ("org.telegram.start".equals(action) || ApplicationLoader.PUSH_RECOVERY_ALARM.equals(action)) {
            final boolean recoveryAlarm = ApplicationLoader.PUSH_RECOVERY_ALARM.equals(action);
            final boolean serviceRunning = NotificationsService.isForegroundRunning();
            if (!serviceRunning) {
                ApplicationLoader.postInitApplication();
            }
            if (!ApplicationLoader.shouldRunPushService()) {
                return;
            }
            PushDiagnostics.record("Recovery receiver: " + (recoveryAlarm ? "alarm" : "restart") + ", service=" + serviceRunning);
            if (recoveryAlarm) {
                ApplicationLoader.onPushRecoveryAlarm();
            }
            // The receiver can finish before the asynchronous difference request completes.
            PushNetworkRecoveryJob.schedule(context);
            if (ApplicationLoader.hasDefaultNetwork()) {
                final PendingResult result = goAsync();
                Utilities.stageQueue.postRunnable(() -> {
                    try {
                        ApplicationLoader.syncBackgroundPush(recoveryAlarm ? "alarm" : "restart");
                    } finally {
                        result.finish();
                    }
                });
            }
            if (!serviceRunning) {
                ApplicationLoader.startPushService();
            }
        }
    }
}
