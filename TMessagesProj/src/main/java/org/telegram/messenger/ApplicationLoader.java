/*
 * This is the source code of Telegram for Android v. 5.x.x.
 * It is licensed under GNU GPL v. 2 or later.
 * You should have received a copy of the license in this archive (see LICENSE).
 *
 * Copyright Nikolai Kudashov, 2013-2018.
 */

package org.telegram.messenger;

import app.exteraless.OpenExteraConfig;
import org.telegram.messenger.simbinding.SimBindController;


import android.annotation.SuppressLint;
import android.app.Activity;
import android.app.AlarmManager;
import android.app.Application;
import android.app.PendingIntent;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.SharedPreferences;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageInfo;
import android.content.res.Configuration;
import android.net.ConnectivityManager;
import android.net.Network;
import android.net.NetworkCapabilities;
import android.net.NetworkInfo;
import android.net.Uri;
import android.os.Build;
import android.os.Handler;
import android.os.PowerManager;
import android.os.Process;
import android.os.SystemClock;
import android.telephony.TelephonyManager;
import android.text.TextUtils;
import android.util.Log;
import android.view.ViewGroup;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.core.content.FileProvider;

import com.google.android.gms.common.ConnectionResult;
import com.google.android.gms.common.GooglePlayServicesUtil;

import org.json.JSONObject;
import org.telegram.messenger.utils.Choreographer60FpsContent;
import org.telegram.messenger.voip.VideoCapturerDevice;
import org.telegram.tgnet.ConnectionsManager;
import org.telegram.tgnet.TLRPC;
import org.telegram.tlgen.*;
import org.telegram.ui.ActionBar.BaseFragment;
import org.telegram.ui.Components.ForegroundDetector;
import org.telegram.ui.Components.UpdateAppAlertDialog;
import org.telegram.ui.Components.ItemOptions;
import org.telegram.ui.Components.UpdateLayout;
import org.telegram.ui.IUpdateLayout;
import org.telegram.ui.LauncherIconController;

import java.io.File;
import java.util.Locale;
import java.util.concurrent.CountDownLatch;

import tw.nekomimi.nekogram.NekoConfig;
import tw.nekomimi.nekogram.utils.AndroidUtil;
import xyz.nextalone.nagram.NaConfig;
import com.google.firebase.crashlytics.FirebaseCrashlytics;

import androidx.camera.camera2.Camera2Config;
import androidx.camera.core.CameraXConfig;

import static android.os.Build.VERSION.SDK_INT;

public class ApplicationLoader extends Application implements CameraXConfig.Provider {

    public static ApplicationLoader applicationLoaderInstance;

    static final String PUSH_RECOVERY_ALARM = "org.telegram.push.RECOVERY_ALARM";
    private static PendingIntent pushRecoveryAlarm;

    @SuppressLint("StaticFieldLeak")
    public static volatile Context applicationContext;
    public static volatile NetworkInfo currentNetworkInfo;
    public static volatile Handler applicationHandler;
    public static final CountDownLatch countDownLatch = new CountDownLatch(1);

    private static ConnectivityManager connectivityManager;
    private static volatile boolean applicationInited = false;
    private static volatile ConnectivityManager.NetworkCallback networkCallback;
    private static final Object networkCallbackLock = new Object();
    private static volatile long lastNetworkCheckTypeTime;
    private static volatile int lastKnownNetworkType = -1;

    public static long startTime;

    public static volatile boolean isScreenOn = false;
    public static volatile boolean mainInterfacePaused = true;
    public static volatile boolean mainInterfaceStopped = true;
    public static volatile boolean externalInterfacePaused = true;
    public static volatile boolean mainInterfacePausedStageQueue = true;
    public static boolean canDrawOverlays;
    public static volatile long mainInterfacePausedStageQueueTime;

    private static PushListenerController.IPushListenerServiceProvider pushProvider;
    private static IMapsProvider mapsProvider;
    private static ILocationServiceProvider locationServiceProvider;
    private Thread.UncaughtExceptionHandler systemUncaughtExceptionHandler;

    @Override
    protected void attachBaseContext(Context base) {
        systemUncaughtExceptionHandler = Thread.getDefaultUncaughtExceptionHandler();
        super.attachBaseContext(base);
        try {
            applicationContext = getApplicationContext();
        } catch (Throwable ignore) {
        }
    }

    public static ILocationServiceProvider getLocationServiceProvider() {
        if (locationServiceProvider == null) {
            locationServiceProvider = new GoogleLocationProvider();
        }
        return locationServiceProvider;
    }

    /*protected ILocationServiceProvider onCreateLocationServiceProvider() {
        return new GoogleLocationProvider();
    }*/

    public static IMapsProvider getMapsProvider() {
        if (mapsProvider == null) {
            if (NekoConfig.useOSMDroidMap.Bool())
                mapsProvider = new OSMDroidMapsProvider();
            else {
                mapsProvider = new GoogleMapsProvider();
            }
        }
        return mapsProvider;
    }

    public static void resetMapsProvider() {
        mapsProvider = null;
    }

    /*protected IMapsProvider onCreateMapsProvider() {
        return new GoogleMapsProvider();
    }*/

    public static PushListenerController.IPushListenerServiceProvider getPushProvider() {
        if (pushProvider == null) {
            pushProvider = PushListenerController.getProvider();
        }
        return pushProvider;
    }

    /*protected PushListenerController.IPushListenerServiceProvider onCreatePushProvider() {
        return PushListenerController.GooglePushListenerServiceProvider.INSTANCE;
    }*/

    public static String getApplicationId() {
        return BuildConfig.APPLICATION_ID;
    }

    /*protected String onGetApplicationId() {
        return null;
    }*/

    public static boolean isHuaweiStoreBuild() {
        return applicationLoaderInstance.isHuaweiBuild();
    }

    public static boolean isStandaloneBuild() {
        return applicationLoaderInstance.isStandalone();
    }

    public static boolean isBetaBuild() {
        return applicationLoaderInstance.isBeta();
    }

    public static boolean isAndroidTestEnvironment() {
        return applicationLoaderInstance.isAndroidTestEnv();
    }

    protected boolean isHuaweiBuild() {
        return false;
    }

    protected boolean isStandalone() {
        return true;
    }

    protected boolean isBeta() {
        return BuildConfig.DEBUG;
    }

    protected boolean isAndroidTestEnv() {
        return false;
    }

    public static File getFilesDirFixed() {
        for (int a = 0; a < 10; a++) {
            File path = ApplicationLoader.applicationContext.getFilesDir();
            if (path != null) {
                return path;
            }
        }
        try {
            ApplicationInfo info = applicationContext.getApplicationInfo();
            File path = new File(info.dataDir, "files");
            path.mkdirs();
            return path;
        } catch (Exception e) {
            FileLog.e(e);
        }
        return new File("/data/data/" + BuildConfig.APPLICATION_ID + "/files");
    }

    public static File getFilesDirFixed(String child) {
        try {
            File path = getFilesDirFixed();
            File dir = new File(path, child);
            dir.mkdirs();

            return dir;
        } catch (Exception e) {
            FileLog.e(e);
        }
        return null;
    }

    public static void postInitApplication() {
        if (applicationInited || applicationContext == null) {
            return;
        }
        applicationInited = true;
        NativeLoader.initNativeLibs(ApplicationLoader.applicationContext);

        try {
            LocaleController.getInstance(); //TODO improve
        } catch (Exception e) {
            e.printStackTrace();
        }

        try {
            connectivityManager = (ConnectivityManager) ApplicationLoader.applicationContext.getSystemService(Context.CONNECTIVITY_SERVICE);
            BroadcastReceiver networkStateReceiver = new BroadcastReceiver() {
                @Override
                public void onReceive(Context context, Intent intent) {
                    scheduleNetworkRefresh();
                }
            };
            IntentFilter filter = new IntentFilter(ConnectivityManager.CONNECTIVITY_ACTION);
            ApplicationLoader.applicationContext.registerReceiver(networkStateReceiver, filter);
            ensureCurrentNetworkGet(true);
        } catch (Exception e) {
            e.printStackTrace();
        }

        try {
            final IntentFilter filter = new IntentFilter(Intent.ACTION_SCREEN_ON);
            filter.addAction(Intent.ACTION_SCREEN_OFF);
            final BroadcastReceiver mReceiver = new ScreenReceiver();
            applicationContext.registerReceiver(mReceiver, filter);
        } catch (Exception e) {
            e.printStackTrace();
        }

        LiteMode.registerBatteryReceiver();

        try {
            PowerManager pm = (PowerManager) ApplicationLoader.applicationContext.getSystemService(Context.POWER_SERVICE);
            isScreenOn = pm.isScreenOn();
            if (BuildVars.LOGS_ENABLED) {
                FileLog.d("screen state = " + isScreenOn);
            }
        } catch (Exception e) {
            e.printStackTrace();
        }

        SharedConfig.loadConfig();
        app.heartgram.HeartGramAnalytics.apply();
        NekoConfig.init();
        NaConfig.init();
        OpenExteraConfig.init();
        app.heartgram.settings.FontLibrary.prepareActiveMetrics(null);
        app.exteraless.icons.IconPacksConfig.init();
        app.exteraless.pillstack.PillStackConfig.init();
        app.exteraless.appearance.AppearanceConfig.init();
        app.exteraless.chats.ChatsConfig.init();
        if (app.exteraless.chats.ChatsConfig.roundVideoQuality.Int() > 0) {
            Utilities.globalQueue.postRunnable(() -> org.telegram.utils.recorder.round.RoundVideoSession.profileBitrate(1, false));
        }
        app.exteraless.general.GeneralConfig.init();
        app.exteraless.utils.UtilsConfig.init();
        app.exteraless.glyph.GlyphConfig.init();
        app.exteraless.glyph.GlyphController.getInstance().init();
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            // Суффикс набора Monet запекается в ThemeInfo.assetName при первой загрузке
            // класса Theme. Если она случилась до загрузки конфигов (процесс поднялся
            // ради ресивера/провайдера), палитра молча откатывалась бы на набор по
            // умолчанию — патчим assetName после инициализации конфигов.
            org.telegram.ui.ActionBar.Theme.reloadMonetThemes();
        }
        app.exteraless.plugins.PluginsController.getInstance().init(applicationContext);
        com.exteragram.messenger.adblock.backend.AdBlockManager.preload();
        if (BuildConfig.DEBUG_TOOLS) {
            app.exteraless.debug.EnergyProfiler.resumeIfEnabled(applicationContext);
        }
        SharedPrefsHelper.init(applicationContext);
        FirebaseCrashlytics.getInstance().setCrashlyticsCollectionEnabled(AndroidUtil.shouldEnableCrashlytics());
        Utilities.globalQueue.postRunnable(app.exteraless.crash.CrashLog::reportOutOfMemory);
        for (int a = 0; a < UserConfig.MAX_ACCOUNT_COUNT; a++) { //TODO improve account
            UserConfig.getInstance(a).loadConfig();
            MessagesController.getInstance(a);
            if (a == 0) {
                SharedConfig.pushStringStatus = "__FIREBASE_GENERATING_SINCE_" + ConnectionsManager.getInstance(a).getCurrentTime() + "__";
            } else {
                ConnectionsManager.getInstance(a);
            }
            TLGen_User user = UserConfig.getInstance(a).getCurrentUser();
            if (user != null) {
                MessagesController.getInstance(a).putUser(user, true);
                SendMessagesHelper.getInstance(a).checkUnsentMessages();
                FeedReports.resume(a);
            }
        }

        app.heartgram.wsproxy.WsProxyManager.onAppStart();
        PushListenerController.reconcilePushRegistration();

        // init fcm
        initPushServices();
        FileLog.d("app initied");

        MediaController.getInstance();
        initAccountServices();
        BillingController.getInstance().startConnection();
        // HTML widgets: the isolated engine's process up front, after the app's own start, so that a widget's first
        // frame does not wait for it.
        AndroidUtilities.runOnUIThread(() -> Utilities.globalQueue.postRunnable(() -> {
            org.telegram.utils.twidget.WidgetSandboxSession.prewarmEngine(applicationContext);
            org.telegram.ui.Dictation.DictationLid.ensureOnStartup(applicationContext);
        }), 3000);
    }

    // Keep login/transport initialization for every slot above. Contact cleanup
    // scans all slots itself, so one pass is sufficient on a logged-out install.
    private static void initAccountServices() {
        boolean checked = false;
        for (int a = 0; a < UserConfig.MAX_ACCOUNT_COUNT; a++) {
            if (!UserConfig.getInstance(a).isClientActivated()) continue;
            ContactsController.getInstance(a).checkAppAccount();
            DownloadController.getInstance(a);
            checked = true;
        }
        if (!checked) ContactsController.getInstance(0).checkAppAccount();
    }

    public ApplicationLoader() {
        super();
    }

    @Override
    public CameraXConfig getCameraXConfig() {
        return Camera2Config.defaultConfig();
    }

    @Override
    public void onCreate() {
        applicationLoaderInstance = this;
        try {
            applicationContext = getApplicationContext();
        } catch (Throwable ignore) {

        }

        super.onCreate();
        if (org.telegram.utils.twidget.WidgetEngineService.isEngineProcess()) {
            return;
        }
        installCrashReportFilter();
        PushDiagnostics.record("Process started");

        // AndroidUtilities must be initialized before FileLog
        final String helloWorld = AndroidUtilities.getHelloWorld();
        PushDiagnostics.recordPreviousExit();

        if (BuildVars.LOGS_ENABLED) {
            FileLog.d(helloWorld);
            FileLog.d("app start time = " + (startTime = SystemClock.elapsedRealtime()));
            try {
                final PackageInfo info = ApplicationLoader.applicationContext.getPackageManager().getPackageInfo(ApplicationLoader.applicationContext.getPackageName(), 0);
                final String abi;
                switch (info.versionCode % 10) {
                    case 1:
                    case 2:
                        abi = "store bundled " + Build.CPU_ABI + " " + Build.CPU_ABI2;
                        break;
                    default:
                    case 9:
                        if (ApplicationLoader.isStandaloneBuild()) {
                            abi = "direct " + Build.CPU_ABI + " " + Build.CPU_ABI2;
                        } else {
                            abi = "universal " + Build.CPU_ABI + " " + Build.CPU_ABI2;
                        }
                        break;
                }
                FileLog.d("buildVersion = " + String.format(Locale.US, "v%s (%d[%d]) %s", info.versionName, info.versionCode / 10, info.versionCode % 10, abi));
            } catch (Exception e) {
                FileLog.e(e);
            }
            FileLog.d("device = manufacturer=" + Build.MANUFACTURER + ", device=" + Build.DEVICE + ", model=" + Build.MODEL + ", product=" + Build.PRODUCT);
        }
        if (applicationContext == null) {
            applicationContext = getApplicationContext();
        }

        NativeLoader.initNativeLibs(ApplicationLoader.applicationContext);

        try {
            ConnectionsManager.native_setJava(false);
        } catch (UnsatisfiedLinkError error) {
            throw new RuntimeException("can't load native libraries " +  Build.CPU_ABI + " lookup folder " + NativeLoader.getAbiFolder());
        }
        new ForegroundDetector(this) {
            @Override
            public void onActivityStarted(Activity activity) {
                boolean wasInBackground = isBackground();
                super.onActivityStarted(activity);
                if (wasInBackground) {
                    ensureCurrentNetworkGet(true);
                    SimBindController.onAppForeground();
                }
            }

            @Override
            public void onActivityStopped(Activity activity) {
                final boolean wasInBackground = isBackground();
                super.onActivityStopped(activity);
                if (!wasInBackground && isBackground()) {
                    SimBindController.onAppBackground();
                }
            }
        };
        if (BuildVars.DEBUG_VERSION) {
            new ANRDetector(FileLog::dumpANR);
        }

        if (BuildVars.LOGS_ENABLED) {
            FileLog.d("load libs time = " + (SystemClock.elapsedRealtime() - startTime));
        }

        applicationHandler = new Handler(applicationContext.getMainLooper());

        org.osmdroid.config.Configuration.getInstance().setUserAgentValue("HeartGram/" + BuildConfig.VERSION_NAME + " (+https://github.com/whyheartone/HeartGram)");
        final File osmdroidBasePath = new File(ApplicationLoader.applicationContext.getCacheDir(), "osmdroid");
        org.osmdroid.config.Configuration.getInstance().setOsmdroidBasePath(osmdroidBasePath);
        org.osmdroid.config.Configuration.getInstance().setOsmdroidTileCache(new File(osmdroidBasePath, "tiles"));

        LauncherIconController.tryFixLauncherIconIfNeeded();
        ProxyRotationController.init();
        app.exteraless.proxy.ProxyPingController.init();
        app.exteraless.links.LinkCleaner.preloadIfEnabled();
        app.exteraless.appearance.M3CircularProgress.prewarm();
        app.heartgram.badges.HeartGramBadges.start();

        //if (BuildConfig.DEBUG_PRIVATE_VERSION) {
        //    Choreographer60FpsContent.getInstance().addFrameCallback(debugEverySecondChecks, 1);
        //}
    }

    // Local Push Service, TFoss implementation
    private final Runnable debugEverySecondChecks = () -> AndroidUtilities.runOnUIThread(() -> {
        NotificationCenter.sanitize();
    });

    public static boolean shouldRunPushService() {
        if (applicationContext == null) {
            return false;
        }
        SharedPreferences preferences = MessagesController.getNotificationsSettings(UserConfig.selectedAccount);
        final int pushServiceType = NaConfig.INSTANCE.getPushServiceType().Int();
        final boolean remoteFailed = TextUtils.isEmpty(SharedConfig.pushString)
                && ("__FIREBASE_FAILED__".equals(SharedConfig.pushStringStatus)
                || UnifiedPushService.UP_FAILED.equals(SharedConfig.pushStringStatus));
        final boolean available = pushServiceType != 0 && PushListenerController.getProvider().hasServices();
        // Token generation can temporarily fail during first launch. Respect FCM-only mode.
        if (pushServiceType == 1 && available && !NaConfig.INSTANCE.getHybridPush().Bool()) return false;
        final boolean remotePush = available && !remoteFailed;
        final boolean hybrid = remotePush && NaConfig.INSTANCE.getHybridPush().Bool();
        if (hybrid) {
            return preferences.getBoolean("pushService", true);
        }
        if (remotePush) {
            return false;
        }
        if (preferences.contains("pushService")) {
            return preferences.getBoolean("pushService", true);
        }
        return pushServiceType == 0 || remoteFailed
                || MessagesController.getMainSettings(UserConfig.selectedAccount).getBoolean("keepAliveService", false);
    }

    public static void startPushService() {
        Utilities.stageQueue.postRunnable(ApplicationLoader::startPushServiceInternal);
    }

    // Accessed only from stageQueue.
    private static boolean tokenRetryPending;
    private static int tokenRetryCount;

    private static void startPushServiceInternal() {
        // A temporary provider failure must not become a persisted user preference.
        final boolean enabled = shouldRunPushService();
        if (!enabled && NaConfig.INSTANCE.getPushServiceType().Int() == 1
                && TextUtils.isEmpty(SharedConfig.pushString)
                && "__FIREBASE_FAILED__".equals(SharedConfig.pushStringStatus)) {
            if (!tokenRetryPending && tokenRetryCount < 3) {
                tokenRetryPending = true;
                Utilities.stageQueue.postRunnable(() -> {
                    tokenRetryPending = false;
                    if (NaConfig.INSTANCE.getPushServiceType().Int() == 1
                            && TextUtils.isEmpty(SharedConfig.pushString) && getPushProvider().hasServices()) {
                        getPushProvider().onRequestPushToken();
                    }
                }, 30_000L << tokenRetryCount++);
            }
        } else if (!TextUtils.isEmpty(SharedConfig.pushString)) {
            tokenRetryCount = 0;
        }
        for (int a = 0; a < UserConfig.MAX_ACCOUNT_COUNT; a++) {
            if (UserConfig.getInstance(a).isClientActivated()) {
                ConnectionsManager manager = ConnectionsManager.getInstance(a);
                manager.setPushConnectionEnabled(manager.isPushConnectionEnabled(enabled));
            }
        }
        if (enabled) {
            AndroidUtilities.runOnUIThread(() -> {
                try {
                    if (!shouldRunPushService()) return;
                    Log.d("TFOSS", "Starting push service...");
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                        applicationContext.startForegroundService(new Intent(applicationContext, NotificationsService.class));
                    } else {
                        applicationContext.startService(new Intent(applicationContext, NotificationsService.class));
                    }
                } catch (Exception e) {
                    Log.e("HeartGram", "Failed to start push service", e);
                    PushNetworkRecoveryJob.schedule(applicationContext);
                    app.exteraless.crash.CrashLog.reportFailure("push_start", e);
                    MessagesController.getGlobalNotificationsSettings().edit()
                            .putLong("lastPushServiceStartFailure", System.currentTimeMillis()).apply();
                }
                try {
                    schedulePushServiceAlarm();
                } catch (RuntimeException e) {
                    PushDiagnostics.record("Recovery alarm unavailable: " + e.getClass().getSimpleName());
                }
                PushNetworkRecoveryJob.schedulePeriodic(applicationContext);
                if (!hasDefaultNetwork()) {
                    PushNetworkRecoveryJob.schedule(applicationContext);
                }
            });

        } else AndroidUtilities.runOnUIThread(() -> {
            if (hasBackgroundPushAccount()) {
                PushNetworkRecoveryJob.schedulePeriodic(applicationContext);
                if (!hasDefaultNetwork()) PushNetworkRecoveryJob.schedule(applicationContext);
            } else {
                PushNetworkRecoveryJob.cancel(applicationContext);
            }
            if (applicationContext.stopService(new Intent(applicationContext, NotificationsService.class))) {
                PushDiagnostics.record("Service stop requested by app, selected account=" + UserConfig.selectedAccount);
            }

            AlarmManager alarm = (AlarmManager) applicationContext.getSystemService(Context.ALARM_SERVICE);
            if (alarm != null) {
                int flags = PendingIntent.FLAG_NO_CREATE | (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M ? PendingIntent.FLAG_IMMUTABLE : 0);
                PendingIntent pintent = PendingIntent.getService(applicationContext, 0, new Intent(applicationContext, NotificationsService.class), flags);
                if (pintent != null) {
                    alarm.cancel(pintent);
                }
                PendingIntent restartIntent = PendingIntent.getService(applicationContext, 1001, new Intent(applicationContext, NotificationsService.class), flags);
                if (restartIntent != null) {
                    alarm.cancel(restartIntent);
                }
                PendingIntent restartBroadcast = PendingIntent.getBroadcast(applicationContext, 1001,
                        new Intent(applicationContext, AppStartReceiver.class).setAction("org.telegram.start"),
                        flags | PendingIntent.FLAG_ONE_SHOT);
                if (restartBroadcast != null) alarm.cancel(restartBroadcast);
                Intent startBroadcast = new Intent("org.telegram.start");
                startBroadcast.setPackage(applicationContext.getPackageName());
                PendingIntent startBroadcastIntent = PendingIntent.getBroadcast(applicationContext, 0, startBroadcast, flags);
                if (startBroadcastIntent != null) {
                    alarm.cancel(startBroadcastIntent);
                }
                PendingIntent recoveryAlarm = PendingIntent.getBroadcast(applicationContext, 0,
                        pushRecoveryAlarmIntent(), flags);
                if (recoveryAlarm != null) {
                    alarm.cancel(recoveryAlarm);
                }
                pushRecoveryAlarm = null;
            }
        });
    }

    private static Intent pushRecoveryAlarmIntent() {
        return new Intent(applicationContext, AppStartReceiver.class).setAction(PUSH_RECOVERY_ALARM);
    }

    private static void schedulePushServiceAlarm() {
        if (pushRecoveryAlarm != null) {
            return;
        }
        AlarmManager alarm = applicationContext.getSystemService(AlarmManager.class);
        if (alarm == null) {
            return;
        }
        Intent legacy = new Intent("org.telegram.start").setPackage(applicationContext.getPackageName());
        PendingIntent legacyAlarm = PendingIntent.getBroadcast(applicationContext, 0, legacy,
                PendingIntent.FLAG_NO_CREATE | PendingIntent.FLAG_IMMUTABLE);
        if (legacyAlarm != null) {
            alarm.cancel(legacyAlarm);
        }
        PendingIntent next = PendingIntent.getBroadcast(applicationContext, 0, pushRecoveryAlarmIntent(),
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
        alarm.setAndAllowWhileIdle(AlarmManager.ELAPSED_REALTIME_WAKEUP,
                SystemClock.elapsedRealtime() + 10 * 60 * 1000L, next);
        pushRecoveryAlarm = next;
    }

    static void onPushRecoveryAlarm() {
        pushRecoveryAlarm = null;
        if (shouldRunPushService()) {
            try {
                schedulePushServiceAlarm();
            } catch (RuntimeException e) {
                PushDiagnostics.record("Recovery alarm unavailable: " + e.getClass().getSimpleName());
            }
            MessagesController.getGlobalNotificationsSettings().edit()
                    .putLong("lastPushRecoveryAlarm", System.currentTimeMillis()).apply();
        }
    }

    public static void onBackgroundForPush() {
        Utilities.stageQueue.postRunnable(() -> {
            try {
                PushNetworkRecoveryJob.armOnPause(applicationContext);
            } catch (RuntimeException e) {
                PushDiagnostics.record("Network check scheduling failed: " + e.getClass().getSimpleName());
            }
        });
    }

    static void onScreenWakeForPush() {
        if (!shouldRunPushService() && !hasBackgroundPushAccount()) {
            return;
        }
        if (hasDefaultNetwork()) {
            catchUpBackgroundPush("screen");
        } else {
            PushNetworkRecoveryJob.schedule(applicationContext);
        }
    }

    @Override
    public void onConfigurationChanged(Configuration newConfig) {
        super.onConfigurationChanged(newConfig);
        // The widget engine's isolated process skips the client's start in onCreate, and so does every callback after it.
        if (org.telegram.utils.twidget.WidgetEngineService.isEngineProcess()) {
            return;
        }
        try {
            LocaleController.getInstance().onDeviceConfigurationChange(newConfig);
            AndroidUtilities.checkDisplaySize(applicationContext, newConfig);
            VideoCapturerDevice.checkScreenCapturerSize();
            AndroidUtilities.resetTabletFlag();
        } catch (Exception e) {
            e.printStackTrace();
        }
    }

    private static void initPushServices() {
        AndroidUtilities.runOnUIThread(() -> {
            // Restore service-free jobs even when the remote token callback is delayed.
            if (NaConfig.INSTANCE.getPushServiceType().Int() == 0 || NaConfig.INSTANCE.getHybridPush().Bool()
                    || hasBackgroundPushAccount()) {
                startPushService();
            }
            if (getPushProvider().hasServices()) {
                getPushProvider().onRequestPushToken();
                AndroidUtilities.runOnUIThread(ApplicationLoader::checkPushTokenTimeout, PUSH_TOKEN_TIMEOUT_MS);
            } else {
                if (BuildVars.LOGS_ENABLED) {
                    FileLog.d("No valid " + getPushProvider().getLogTitle() + " APK found.");
                }
                SharedConfig.pushStringStatus = "__NO_GOOGLE_PLAY_SERVICES__";
                PushListenerController.sendRegistrationToServer(getPushProvider().getPushType(), null);
                startPushService();
            }
        }, 1000);
    }

    private static final long PUSH_TOKEN_TIMEOUT_MS = 60_000;

    private static void checkPushTokenTimeout() {
        final String status = SharedConfig.pushStringStatus;
        if (!TextUtils.isEmpty(SharedConfig.pushString) || status == null || !status.contains("_GENERATING_SINCE_")) {
            return;
        }
        final int pushType = getPushProvider().getPushType();
        FileLog.d(getPushProvider().getLogTitle() + " token request timed out");
        if (pushType == PushListenerController.PUSH_TYPE_WEB) {
            SharedConfig.pushStringStatus = UnifiedPushService.UP_FAILED;
        } else {
            GooglePushListenerServiceProvider.lastError = "no token after " + PUSH_TOKEN_TIMEOUT_MS / 1000 + " s";
            SharedConfig.pushStringStatus = "__FIREBASE_FAILED__";
        }
        PushListenerController.sendRegistrationToServer(pushType, null);
        startPushService();
    }

    /*private boolean checkPlayServices() {
        try {
            int resultCode = GooglePlayServicesUtil.isGooglePlayServicesAvailable(this);
            return resultCode == ConnectionResult.SUCCESS;
        } catch (Exception e) {
            FileLog.e(e);
        }
        return true;
    }*/

    private static final Runnable refreshNetwork = () -> {
        ensureCurrentNetworkGet(true);
        lastKnownNetworkType = -1;
        final boolean slow = isConnectionSlow();
        for (int a = 0; a < UserConfig.MAX_ACCOUNT_COUNT; a++) {
            ConnectionsManager manager = ConnectionsManager.getInstance(a);
            manager.checkConnection();
            FileLoader.onNetworkChangedIfLoaded(a, slow);
            // Share the process-wide, debounced connectivity signal instead of
            // one BroadcastReceiver for each (including empty) account slot.
            if (UserConfig.getInstance(a).isClientActivated()) {
                DownloadController.getInstance(a).checkAutodownloadSettings();
            }
        }
        if (!shouldRunPushService() && !hasBackgroundPushAccount()) {
            return;
        }
        if (hasDefaultNetwork()) {
            catchUpBackgroundPush("network");
        } else {
            PushNetworkRecoveryJob.schedule(applicationContext);
        }
    };

    private static final PushRecoveryPolicy backgroundPushPolicy = new PushRecoveryPolicy(UserConfig.MAX_ACCOUNT_COUNT);

    static boolean hasBackgroundPushAccount() {
        for (int a = 0; a < UserConfig.MAX_ACCOUNT_COUNT; a++) {
            if (UserConfig.getInstance(a).isClientActivated()
                    && ConnectionsManager.getInstance(a).isPushConnectionEnabled()) return true;
        }
        return false;
    }

    static boolean hasDefaultNetwork() {
        try {
            ConnectivityManager manager = connectivityManager;
            if (manager == null && applicationContext != null) {
                manager = applicationContext.getSystemService(ConnectivityManager.class);
            }
            return manager != null && manager.getActiveNetwork() != null;
        } catch (RuntimeException e) {
            PushDiagnostics.record("Network state unavailable: " + e.getClass().getSimpleName());
            return false;
        }
    }

    static void catchUpBackgroundPush(String source) {
        Utilities.stageQueue.postRunnable(() -> syncBackgroundPush(source));
    }

    static void syncBackgroundPush(String source) {
        syncBackgroundPush(source, -1L);
    }

    static void syncBackgroundPush(String source, long retrySince) {
        final boolean serviceEnabled = shouldRunPushService();
        String skipped = !mainInterfacePaused && isScreenOn ? "foreground"
                : !serviceEnabled && !hasBackgroundPushAccount() ? "disabled" : !hasDefaultNetwork() ? "no network" : null;
        if (skipped != null) {
            PushDiagnostics.record("Sync " + source + " skipped: " + skipped);
            MessagesController.getGlobalNotificationsSettings().edit()
                    .putLong("lastPushSyncSkippedTime", System.currentTimeMillis())
                    .putString("lastPushSyncSkippedReason", source + ": " + skipped).apply();
            return;
        }
        final long now = SystemClock.elapsedRealtime();
        boolean requested = false;
        for (int a = 0; a < UserConfig.MAX_ACCOUNT_COUNT; a++) {
            if (!UserConfig.getInstance(a).isClientActivated()) {
                continue;
            }
            ConnectionsManager manager = ConnectionsManager.getInstance(a);
            if (!manager.isPushConnectionEnabled(serviceEnabled)) continue;
            MessagesController messages = MessagesController.getInstance(a);
            if (!backgroundPushPolicy.begin(a, UserConfig.getInstance(a).getClientUserId(), now,
                    source, retrySince, messages.lastBackgroundDifferenceSuccessElapsed)) continue;
            if (!requested) {
                KeepAliveJob.startJob();
                requested = true;
            }
            manager.checkConnection();
            manager.resumeNetworkMaybe();
            messages.getDifferenceForBackgroundPush();
        }
        if (requested) {
            MessagesController.getGlobalNotificationsSettings().edit()
                    .putLong("lastBackgroundPushSync", System.currentTimeMillis())
                    .putString("lastBackgroundPushSyncSource", source).apply();
        }
    }

    private static void scheduleNetworkRefresh() {
        // A VPN handoff can deliver the broadcast and several callbacks for the same change.
        synchronized (refreshNetwork) {
            AndroidUtilities.cancelRunOnUIThread(refreshNetwork);
            AndroidUtilities.runOnUIThread(refreshNetwork, 250);
        }
    }

    private static long lastNetworkCheck = -1;
    private static void ensureCurrentNetworkGet() {
        final long now = System.currentTimeMillis();
        ensureCurrentNetworkGet(now - lastNetworkCheck > 5000);
        lastNetworkCheck = now;
    }

    private static void ensureCurrentNetworkGet(boolean force) {
        if (force || currentNetworkInfo == null) {
            try {
                if (connectivityManager == null) {
                    connectivityManager = (ConnectivityManager) ApplicationLoader.applicationContext.getSystemService(Context.CONNECTIVITY_SERVICE);
                }
                currentNetworkInfo = connectivityManager.getActiveNetworkInfo();
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N && networkCallback == null) {
                    synchronized (networkCallbackLock) {
                        if (networkCallback != null) return;
                        ConnectivityManager.NetworkCallback callback = new ConnectivityManager.NetworkCallback() {
                            private Network validatedNetwork;
                            private Network meteringNetwork;
                            private boolean unmetered;

                            @Override
                            public void onAvailable(@NonNull Network network) {
                                PushDiagnostics.record("Default network available");
                                app.heartgram.wsproxy.WsProxyManager.networkChanged();
                                lastKnownNetworkType = -1;
                                scheduleNetworkRefresh();
                            }

                            @Override
                            public void onLost(@NonNull Network network) {
                                PushDiagnostics.record("Default network lost");
                                if (network.equals(validatedNetwork)) validatedNetwork = null;
                                if (network.equals(meteringNetwork)) meteringNetwork = null;
                                lastKnownNetworkType = -1;
                                scheduleNetworkRefresh();
                            }

                            @Override
                            public void onCapabilitiesChanged(@NonNull Network network, @NonNull NetworkCapabilities networkCapabilities) {
                                boolean nextUnmetered = networkCapabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_METERED);
                                if (!network.equals(meteringNetwork) || unmetered != nextUnmetered) {
                                    meteringNetwork = network;
                                    unmetered = nextUnmetered;
                                    lastKnownNetworkType = -1;
                                    scheduleNetworkRefresh();
                                }
                                if (networkCapabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)) {
                                    if (!network.equals(validatedNetwork)) {
                                        validatedNetwork = network;
                                        PushDiagnostics.record("Default network validated, VPN=" + networkCapabilities.hasTransport(NetworkCapabilities.TRANSPORT_VPN));
                                        scheduleNetworkRefresh();
                                    }
                                } else if (network.equals(validatedNetwork)) {
                                    validatedNetwork = null;
                                }
                            }
                        };
                        connectivityManager.registerDefaultNetworkCallback(callback);
                        networkCallback = callback;
                    }
                }
            } catch (Throwable ignore) {

            }
        }
    }

    public static boolean isRoaming() {
        try {
            ensureCurrentNetworkGet(false);
            return currentNetworkInfo != null && currentNetworkInfo.isRoaming();
        } catch (Exception e) {
            FileLog.e(e);
        }
        return false;
    }

    public static boolean isConnectedOrConnectingToWiFi() {
        try {
            ensureCurrentNetworkGet(false);
            if (currentNetworkInfo != null && (currentNetworkInfo.getType() == ConnectivityManager.TYPE_WIFI || currentNetworkInfo.getType() == ConnectivityManager.TYPE_ETHERNET)) {
                NetworkInfo.State state = currentNetworkInfo.getState();
                if (state == NetworkInfo.State.CONNECTED || state == NetworkInfo.State.CONNECTING || state == NetworkInfo.State.SUSPENDED) {
                    return true;
                }
            }
        } catch (Exception e) {
            FileLog.e(e);
        }
        return false;
    }

    public static boolean isConnectedToWiFi() {
        try {
            ensureCurrentNetworkGet(false);
            if (currentNetworkInfo != null && (currentNetworkInfo.getType() == ConnectivityManager.TYPE_WIFI || currentNetworkInfo.getType() == ConnectivityManager.TYPE_ETHERNET) && currentNetworkInfo.getState() == NetworkInfo.State.CONNECTED) {
                return true;
            }
        } catch (Exception e) {
            FileLog.e(e);
        }
        return false;
    }

    public static boolean isConnectionSlow() {
        try {
            ensureCurrentNetworkGet(false);
            if (currentNetworkInfo != null && currentNetworkInfo.getType() == ConnectivityManager.TYPE_MOBILE) {
                switch (currentNetworkInfo.getSubtype()) {
                    case TelephonyManager.NETWORK_TYPE_1xRTT:
                    case TelephonyManager.NETWORK_TYPE_CDMA:
                    case TelephonyManager.NETWORK_TYPE_EDGE:
                    case TelephonyManager.NETWORK_TYPE_GPRS:
                    case TelephonyManager.NETWORK_TYPE_IDEN:
                        return true;
                }
            }
        } catch (Throwable ignore) {

        }
        return false;
    }

    public static int getAutodownloadNetworkType() {
        try {
            ensureCurrentNetworkGet(false);
            if (currentNetworkInfo == null) {
                return StatsController.TYPE_MOBILE;
            }
            if (currentNetworkInfo.getType() == ConnectivityManager.TYPE_WIFI || currentNetworkInfo.getType() == ConnectivityManager.TYPE_ETHERNET) {
                int cached = lastKnownNetworkType;
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N && (cached == StatsController.TYPE_MOBILE || cached == StatsController.TYPE_WIFI)
                        && SystemClock.elapsedRealtime() - lastNetworkCheckTypeTime < 5000) {
                    return cached;
                }
                int measured = connectivityManager.isActiveNetworkMetered() ? StatsController.TYPE_MOBILE : StatsController.TYPE_WIFI;
                lastNetworkCheckTypeTime = SystemClock.elapsedRealtime();
                lastKnownNetworkType = measured;
                return measured;
            }
            if (currentNetworkInfo.isRoaming()) {
                return StatsController.TYPE_ROAMING;
            }
        } catch (Exception e) {
            FileLog.e(e);
        }
        return StatsController.TYPE_MOBILE;
    }

    public static int getCurrentNetworkType() {
        if (isConnectedOrConnectingToWiFi()) {
            return StatsController.TYPE_WIFI;
        } else if (isRoaming()) {
            return StatsController.TYPE_ROAMING;
        } else {
            return StatsController.TYPE_MOBILE;
        }
    }

    public static boolean isNetworkOnlineFast() {
        try {
            ensureCurrentNetworkGet(false);
            if (currentNetworkInfo == null) {
                return true;
            }
            if (currentNetworkInfo.isConnectedOrConnecting() || currentNetworkInfo.isAvailable()) {
                return true;
            }

            NetworkInfo netInfo = connectivityManager.getNetworkInfo(ConnectivityManager.TYPE_MOBILE);
            if (netInfo != null && netInfo.isConnectedOrConnecting()) {
                return true;
            } else {
                netInfo = connectivityManager.getNetworkInfo(ConnectivityManager.TYPE_WIFI);
                if (netInfo != null && netInfo.isConnectedOrConnecting()) {
                    return true;
                }
            }
        } catch (Exception e) {
            FileLog.e(e);
            return true;
        }
        return false;
    }

    public static boolean isNetworkOnlineRealtime() {
        try {
            ConnectivityManager connectivityManager = (ConnectivityManager) ApplicationLoader.applicationContext.getSystemService(Context.CONNECTIVITY_SERVICE);
            NetworkInfo netInfo = connectivityManager.getActiveNetworkInfo();
            if (netInfo != null && (netInfo.isConnectedOrConnecting() || netInfo.isAvailable())) {
                return true;
            }

            netInfo = connectivityManager.getNetworkInfo(ConnectivityManager.TYPE_MOBILE);

            if (netInfo != null && netInfo.isConnectedOrConnecting()) {
                return true;
            } else {
                netInfo = connectivityManager.getNetworkInfo(ConnectivityManager.TYPE_WIFI);
                if (netInfo != null && netInfo.isConnectedOrConnecting()) {
                    return true;
                }
            }
        } catch (Exception e) {
            FileLog.e(e);
            return true;
        }
        return false;
    }

    public static boolean isNetworkOnline() {
        boolean result = isNetworkOnlineRealtime();
        if (BuildVars.DEBUG_PRIVATE_VERSION) {
            boolean result2 = isNetworkOnlineFast();
            if (result != result2) {
                FileLog.d("network online mismatch");
            }
        }
        return result;
    }

    public static void startAppCenter(Activity context) {
        applicationLoaderInstance.startAppCenterInternal(context);
    }

    public static void checkForUpdates() {
        applicationLoaderInstance.checkForUpdatesInternal();
    }

    public static void appCenterLog(Throwable e) {
        applicationLoaderInstance.appCenterLogInternal(e);
    }

    protected void appCenterLogInternal(Throwable e) {

    }

    protected void checkForUpdatesInternal() {

    }

    protected void startAppCenterInternal(Activity context) {

    }

    public static void logDualCamera(boolean success, boolean vendor) {
        applicationLoaderInstance.logDualCameraInternal(success, vendor);
    }

    protected void logDualCameraInternal(boolean success, boolean vendor) {

    }

    public boolean checkApkInstallPermissions(final Context context) {
        return false;
    }

    public boolean openApkInstall(Activity activity, TLRPC.Document document) {
        boolean exists = false;
        try {
            String fileName = FileLoader.getAttachFileName(document);
            File f = FileLoader.getInstance(UserConfig.selectedAccount).getPathToAttach(document, true);
            if (exists = f.exists()) {
                Intent intent = new Intent(Intent.ACTION_VIEW);
                intent.setFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);

                if (Build.VERSION.SDK_INT >= 24) {
                    intent.setDataAndType(FileProvider.getUriForFile(activity, ApplicationLoader.getApplicationId() + ".provider", f), "application/vnd.android.package-archive");
                } else {
                    intent.setDataAndType(Uri.fromFile(f), "application/vnd.android.package-archive");
                }
                try {
                    activity.startActivityForResult(intent, 500);
                } catch (Exception e) {
                    FileLog.e(e);
                }
            }
        } catch (Exception e) {
            FileLog.e(e);
        }
        return exists;
    }

    @Nullable
    public static Intent registerReceiverNotExported(@Nullable BroadcastReceiver receiver, IntentFilter filter) {
        return ApplicationLoader.registerReceiverNotExported(ApplicationLoader.applicationContext, receiver, filter);
    }

    @Nullable
    public static Intent registerReceiverNotExported(Context context, @Nullable BroadcastReceiver receiver, IntentFilter filter) {
        if (SDK_INT < 33) {
            return context.registerReceiver(receiver, filter);
        } else {
            return context.registerReceiver(receiver, filter, Context.RECEIVER_NOT_EXPORTED);
        }
    }

    public boolean showUpdateAppPopup(Context context, TLGen_help_AppUpdate_appUpdate update, int account) {
        try {
            (new UpdateAppAlertDialog(context, update, account)).show();
        } catch (Exception e) {
            FileLog.e(e);
        }
        return true;
    }

    public boolean showCustomUpdateAppPopup(Context context, BetaUpdate update, int account) {
        return false;
    }

    public IUpdateLayout takeUpdateLayout(Activity activity, ViewGroup sideMenuContainer) {
        return new UpdateLayout(activity, sideMenuContainer);
    }

    public void processUpdate(int currentAccount, TLGen_Update update) {

    }

    public boolean onSuggestionFill(String suggestion, CharSequence[] output, boolean[] closeable) {
        return false;
    }

    public boolean onSuggestionClick(String suggestion) {
        return false;
    }

    public void addItemOptions(ItemOptions itemOptions) {

    }

    public boolean checkRequestPermissionResult(int requestCode, String[] permissions, int[] grantResults) {
        return false;
    }

    public boolean consumePush(int account, JSONObject json) {
        return false;
    }

    public void onResume() {

    }

    public boolean onPause() {
        return false;
    }

    public BaseFragment openSettings(int n) {
        return null;
    }

    public boolean isCustomUpdate() {
        return false;
    }
    public void downloadUpdate() {}
    public void cancelDownloadingUpdate() {}
    public boolean isDownloadingUpdate() {
        return false;
    }
    public float getDownloadingUpdateProgress() {
        return 0.0f;
    }
    public void checkUpdate(boolean force, Runnable whenDone) {}
    public BetaUpdate getUpdate() {
        return null;
    }
    public File getDownloadedUpdateFile() {
        return null;
    }

    private void installCrashReportFilter() {
        Thread.UncaughtExceptionHandler crashlyticsHandler = Thread.getDefaultUncaughtExceptionHandler();
        Thread.setDefaultUncaughtExceptionHandler((thread, error) -> {
            app.exteraless.plugins.PluginsWatchdog.onUncaughtException(error);
            app.exteraless.crash.CrashLog.record(thread, error);
            if (AndroidUtil.shouldReportCrashToCrashlytics(error)) {
                if (crashlyticsHandler != null) {
                    app.exteraless.crash.CrashLog.putCrashlyticsKeys(error);
                    crashlyticsHandler.uncaughtException(thread, error);
                    return;
                }
            } else if (systemUncaughtExceptionHandler != null) {
                systemUncaughtExceptionHandler.uncaughtException(thread, error);
                return;
            }
            Process.killProcess(Process.myPid());
            System.exit(10);
        });
    }
}
