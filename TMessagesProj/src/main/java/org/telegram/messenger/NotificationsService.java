/*
- This is the source code of Telegram for Android v. 1.3.x.
- It is licensed under GNU GPL v. 2 or later.
- You should have received a copy of the license in this archive (see LICENSE).
 *
- Copyright Nikolai Kudashov, 2013-2018.
 */

package org.telegram.messenger;

import android.app.AlarmManager;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.ServiceInfo;
import android.os.Build;
import android.os.IBinder;
import android.os.SystemClock;
import android.util.Log;

import androidx.core.app.NotificationCompat;

import org.telegram.tgnet.ConnectionsManager;

import xyz.nextalone.nagram.NaConfig;

public class NotificationsService extends Service {

    private static final String CHANNEL_ID = "push_service_channel";
    private static final String CHANNEL_ID_QUIET = "push_service_channel_min";
    private static volatile boolean foregroundRunning;

    private final Runnable keepAliveRunnable = new Runnable() {
        @Override
        public void run() {
            keepConnectionsAlive();
            ApplicationLoader.catchUpBackgroundPush("service");
            Utilities.stageQueue.postRunnable(this, 240_000L);
        }
    };

    private Boolean lastVisibleState;

    public static boolean isForegroundRunning() {
        return foregroundRunning;
    }

    @Override
    public void onCreate() {
        super.onCreate();
        ApplicationLoader.postInitApplication();
        goForeground();
        if (!ApplicationLoader.shouldRunPushService()) {
            stopSelf();
            return;
        }
        Utilities.stageQueue.cancelRunnable(keepAliveRunnable);
        Utilities.stageQueue.postRunnable(keepAliveRunnable);
    }

    private void keepConnectionsAlive() {
        Utilities.stageQueue.postRunnable(() -> {
            for (int a = 0; a < UserConfig.MAX_ACCOUNT_COUNT; a++) {
                if (UserConfig.getInstance(a).isClientActivated()) {
                    ConnectionsManager cm = ConnectionsManager.getInstance(a);
                    cm.setPushConnectionEnabled(true);
                    cm.resumeNetworkMaybe();
                }
            }
        });
    }

    private void goForeground() {
        final boolean visible = NaConfig.INSTANCE.getPushServiceTypeInAppDialog().Bool();
        final String channelId = visible ? CHANNEL_ID : CHANNEL_ID_QUIET;
        NotificationManager notificationManager = (NotificationManager) getSystemService(Context.NOTIFICATION_SERVICE);
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && notificationManager != null) {
            NotificationChannel channel = new NotificationChannel(
                    channelId,
                    LocaleController.getString(R.string.NagramXPushService),
                    visible ? NotificationManager.IMPORTANCE_DEFAULT : NotificationManager.IMPORTANCE_MIN
            );
            channel.setShowBadge(false);
            channel.enableLights(false);
            channel.enableVibration(false);
            channel.setSound(null, null);
            notificationManager.createNotificationChannel(channel);
        }

        NotificationCompat.Builder builder = new NotificationCompat.Builder(this, channelId)
                .setShowWhen(false)
                .setOngoing(true)
                .setSilent(true)
                .setOnlyAlertOnce(true)
                .setLocalOnly(true)
                .setPriority(visible ? NotificationCompat.PRIORITY_DEFAULT : NotificationCompat.PRIORITY_MIN)
                .setVisibility(NotificationCompat.VISIBILITY_SECRET)
                .setSmallIcon(R.drawable.exteraless_notification)
                .setContentText(LocaleController.getString(R.string.NagramXPushService));
        if (!visible) {
            builder.setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_DEFERRED);
        }
        Notification notification = builder.build();
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                startForeground(9999, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_REMOTE_MESSAGING);
            } else {
                startForeground(9999, notification);
            }
            if (!foregroundRunning) {
                MessagesController.getGlobalNotificationsSettings().edit()
                        .putLong("lastPushServiceStart", System.currentTimeMillis()).apply();
            }
            if (!foregroundRunning) PushDiagnostics.record("Push service entered foreground");
            foregroundRunning = true;
            lastVisibleState = visible;
        } catch (Throwable e) {
            Log.e("HeartGram", "Failed to start push service", e);
            if (e instanceof Exception) app.exteraless.crash.CrashLog.reportFailure("push_foreground", (Exception) e);
            MessagesController.getGlobalNotificationsSettings().edit()
                    .putLong("lastPushServiceStartFailure", System.currentTimeMillis()).apply();
        }
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        final boolean visible = NaConfig.INSTANCE.getPushServiceTypeInAppDialog().Bool();
        if (lastVisibleState == null || lastVisibleState != visible) {
            goForeground();
        }
        if (!ApplicationLoader.shouldRunPushService()) {
            try {
                stopForeground(true);
            } catch (Throwable ignore) {
            }
            stopSelf();
            return START_NOT_STICKY;
        }
        keepConnectionsAlive();
        return START_STICKY;
    }

    @Override
    public void onTaskRemoved(Intent rootIntent) {
        super.onTaskRemoved(rootIntent);
        PushDiagnostics.record("Task removed");
        requestRestart();
    }

    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }

    @Override
    public void onDestroy() {
        PushDiagnostics.record("Push service destroyed");
        foregroundRunning = false;
        Utilities.stageQueue.cancelRunnable(keepAliveRunnable);
        super.onDestroy();
        try {
            stopForeground(true);
        } catch (Throwable ignore) {
        }
        requestRestart();
    }

    private void requestRestart() {
        if (ApplicationLoader.shouldRunPushService()) {
            Intent intent = new Intent(this, AppStartReceiver.class).setAction("org.telegram.start");
            try {
                sendBroadcast(intent);
            } catch (Exception ignored) {
            }

            try {
                // Let the receiver enqueue a network job even when Android blocks a service start.
                PendingIntent pendingIntent = PendingIntent.getBroadcast(
                        getApplicationContext(),
                        1001,
                        intent,
                        PendingIntent.FLAG_ONE_SHOT | PendingIntent.FLAG_IMMUTABLE
                );
                AlarmManager alarmManager = (AlarmManager) getSystemService(Context.ALARM_SERVICE);
                if (alarmManager != null) {
                    alarmManager.setAndAllowWhileIdle(
                            AlarmManager.ELAPSED_REALTIME_WAKEUP,
                            SystemClock.elapsedRealtime() + 3000L,
                            pendingIntent
                    );
                }
            } catch (RuntimeException e) {
                PushDiagnostics.record("Restart alarm failed: " + e.getClass().getSimpleName());
            }
        }
    }
}
