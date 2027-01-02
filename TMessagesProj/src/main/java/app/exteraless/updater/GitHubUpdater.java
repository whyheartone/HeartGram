package app.exteraless.updater;

import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.net.Uri;
import android.os.Build;
import android.text.TextUtils;

import androidx.core.content.FileProvider;

import org.json.JSONArray;
import org.json.JSONObject;
import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.ApplicationLoader;
import org.telegram.messenger.BuildConfig;
import org.telegram.messenger.BuildVars;
import org.telegram.messenger.FileLog;
import org.telegram.messenger.LocaleController;
import org.telegram.messenger.R;
import org.telegram.messenger.Utilities;
import org.telegram.ui.ActionBar.BaseFragment;
import org.telegram.ui.Components.BulletinFactory;
import org.telegram.ui.LaunchActivity;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.security.MessageDigest;
import java.text.SimpleDateFormat;
import java.util.Locale;
import java.util.TimeZone;
import java.util.concurrent.TimeUnit;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import okhttp3.Call;
import okhttp3.OkHttpClient;
import okhttp3.Request;
import okhttp3.Response;
import okhttp3.ResponseBody;
import tw.nekomimi.nekogram.helpers.remote.UpdateHelper;
import xyz.nextalone.nagram.NaConfig;

public final class GitHubUpdater {

    private static final String REPO = "whyheartone/HeartGram";
    public static final String RELEASES_URL = "https://github.com/" + REPO + "/releases";
    private static final String API = "https://api.github.com/repos/" + REPO;
    private static final long AUTO_INTERVAL = TimeUnit.HOURS.toMillis(1);
    private static final String PREFS = "exteraless_updater";
    private static final String KEY_LAST_CHECK = "last_check";
    private static final String KEY_SKIPPED = "skipped_tag";
    private static final String KEY_HIDE_BANNER = "hide_banner";
    private static final Pattern VERSION = Pattern.compile("(\\d+)\\.(\\d+)\\.(\\d+)");

    // найденное обновление: показывается кнопкой «Обновить» в списке чатов, пока человек его не поставит
    private static volatile Release pending;
    private static final java.util.List<Runnable> pendingListeners = new java.util.concurrent.CopyOnWriteArrayList<>();
    // The label orders builds. Only GitHub's prerelease flag determines the channel.
    private static final Pattern BETA = Pattern.compile("beta[ .-]?(\\d+(?:\\.\\d+)*)", Pattern.CASE_INSENSITIVE);

    public static Release pendingRelease() {
        if (pending == null) {
            try {
                String raw = prefs().getString("pending_release", null);
                if (raw != null) {
                    JSONObject o = new JSONObject(raw);
                    Release r = new Release();
                    r.tag = o.optString("tag");
                    r.name = o.optString("name");
                    r.body = o.optString("body");
                    r.apkUrl = o.optString("apkUrl");
                    r.apkName = o.optString("apkName");
                    r.apkSize = o.optLong("apkSize");
                    r.apkDigest = o.optString("apkDigest");
                    r.published = o.optLong("published");
                    r.prerelease = o.optBoolean("prerelease", betaParts(r.tag, r.name, r.apkName) != null);
                    // уже установленное, устаревшее или не подходящее под выбранный канал не показываем
                    if (ReleaseApks.rank(r.apkName, Build.SUPPORTED_ABIS) != Integer.MAX_VALUE
                            && !Boolean.FALSE.equals(compareReleasesLocal(r)) && matchesCurrentChannel(r)) {
                        pending = r;
                    } else {
                        prefs().edit().remove("pending_release").apply();
                    }
                }
            } catch (Exception ignored) {
            }
        }
        Release current = pending;
        if (current != null && (!matchesCurrentChannel(current) || isSkipped(current))) {
            return null;
        }
        return current;
    }

    public static boolean matchesCurrentChannel(Release r) {
        if (r == null) {
            return false;
        }
        int channel = NaConfig.INSTANCE.getAutoUpdateChannel().Int();
        if (channel == UpdateHelper.UPDATE_OFF) {
            return false;
        }
        return !r.prerelease || channel == UpdateHelper.UPDATE_CHANNEL_BETA;
    }

    public static boolean isBannerHidden() {
        return prefs().getBoolean(KEY_HIDE_BANNER, false);
    }

    public static void setBannerHidden(boolean hidden) {
        prefs().edit().putBoolean(KEY_HIDE_BANNER, hidden).apply();
        notifyListeners();
    }

    private static boolean isSkipped(Release r) {
        return r != null && !TextUtils.isEmpty(r.tag)
                && TextUtils.equals(r.tag, prefs().getString(KEY_SKIPPED, null));
    }

    public static void onChannelChanged() {
        Release current = pending;
        if (current == null) {
            // Загрузит и при несоответствии каналу сразу очистит prefs.
            pendingRelease();
        } else if (!matchesCurrentChannel(current) || Boolean.FALSE.equals(compareReleasesLocal(current)) || isSkipped(current)) {
            setPending(null);
            return;
        }
        notifyListeners();
    }

    public static void setAutoCheckChannel(int channel) {
        NaConfig.INSTANCE.getAutoUpdateChannel().setConfigInt(channel);
        prefs().edit().remove(KEY_LAST_CHECK).apply();
        if (channel == UpdateHelper.UPDATE_OFF) {
            UpdateHelper.cleanAppUpdate();
        }
        onChannelChanged();
    }

    static void syncFromSheet(Release found, Boolean newer, boolean failed) {
        if (failed) {
            return;
        }
        if (found != null && Boolean.TRUE.equals(newer) && matchesCurrentChannel(found) && !isSkipped(found)) {
            setPending(found);
        } else if (Boolean.FALSE.equals(newer) || found == null) {
            setPending(null);
        }
    }

    private static void setPending(Release r) {
        pending = r;
        try {
            if (r == null) {
                prefs().edit().remove("pending_release").apply();
            } else {
                JSONObject o = new JSONObject();
                o.put("tag", r.tag);
                o.put("name", r.name);
                o.put("body", r.body);
                o.put("apkUrl", r.apkUrl);
                o.put("apkName", r.apkName);
                o.put("apkSize", r.apkSize);
                o.put("apkDigest", r.apkDigest);
                o.put("published", r.published);
                o.put("prerelease", r.prerelease);
                prefs().edit().putString("pending_release", o.toString()).apply();
            }
        } catch (Exception ignored) {
        }
        notifyListeners();
    }

    private static volatile long dlDone, dlTotal;
    private static volatile Release downloadingRelease;

    /** Релиз, который сейчас скачивается в фоне (или null). */
    public static Release downloadingRelease() {
        return download == null ? null : downloadingRelease;
    }

    public static long downloadDone() {
        return dlDone;
    }

    public static long downloadTotal() {
        return dlTotal;
    }

    /** Процент скачивания в фоне (или -1, если не качается). */
    public static int downloadPercent() {
        if (download == null) {
            return -1;
        }
        return dlTotal > 0 ? (int) (dlDone * 100 / dlTotal) : 0;
    }

    private static void notifyListeners() {
        for (Runnable l : pendingListeners) {
            l.run();
        }
    }

    public static void addPendingListener(Runnable l) {
        pendingListeners.add(l);
    }

    public static void removePendingListener(Runnable l) {
        pendingListeners.remove(l);
    }

    /** Открывает окно обновления для найденной версии (кнопка «Обновить»). */
    public static void openPending() {
        Release r = downloadingRelease() != null ? downloadingRelease() : pendingRelease();
        if (r != null) {
            show(r);
        }
    }

    private static int[] betaParts(String... sources) {
        for (String text : sources) {
            if (text == null) {
                continue;
            }
            Matcher m = BETA.matcher(text);
            if (m.find()) {
                String[] raw = m.group(1).split("\\.");
                int[] parts = new int[raw.length];
                for (int i = 0; i < raw.length; i++) {
                    parts[i] = Integer.parseInt(raw[i]);
                }
                return parts;
            }
        }
        return null;
    }

    private static int compareBeta(int[] a, int[] b) {
        int max = Math.max(a.length, b.length);
        for (int i = 0; i < max; i++) {
            int va = i < a.length ? a[i] : 0;
            int vb = i < b.length ? b[i] : 0;
            if (va != vb) {
                return Integer.compare(va, vb);
            }
        }
        return 0;
    }

    /** Локальное сравнение релизов по базовой версии и многокомпонентному номеру беты (beta19, beta19.1, beta19.10). */
    private static Boolean compareReleasesLocal(Release release) {
        if (release == null) {
            return null;
        }
        Integer versionOrder = compareVersion(release);
        if (versionOrder != null && versionOrder != 0) {
            return versionOrder > 0;
        }
        int[] remoteBeta = betaParts(release.tag, release.name, release.apkName);
        int[] localBeta = betaParts(BuildConfig.BUILD_BETA_LABEL, BuildConfig.VERSION_NAME);
        if (remoteBeta != null && localBeta != null) {
            return compareBeta(remoteBeta, localBeta) > 0;
        }
        return null;
    }

    private static volatile OkHttpClient client;
    private static volatile boolean checking;
    private static volatile Call download;

    private GitHubUpdater() {
    }

    public static final class Release {
        public String tag;
        public String name;
        public String body;
        public String apkUrl;
        public String apkName;
        public long apkSize;
        private String apkDigest;
        public long published;
        public boolean prerelease;

        public String displayVersion() {
            String value = TextUtils.isEmpty(tag) ? name : tag;
            return value != null && value.startsWith("v") ? value.substring(1) : value;
        }
    }

    public interface CheckCallback {
        void onChecked(Release release, Boolean newer, boolean failed);
    }

    public interface DownloadListener {
        void onProgress(long done, long total);

        void onFinished(boolean success, boolean canceled);
    }

    private static OkHttpClient client() {
        if (client == null) {
            synchronized (GitHubUpdater.class) {
                if (client == null) {
                    client = new OkHttpClient.Builder()
                            .connectTimeout(20, TimeUnit.SECONDS)
                            .readTimeout(60, TimeUnit.SECONDS)
                            .build();
                }
            }
        }
        return client;
    }

    private static SharedPreferences prefs() {
        return ApplicationLoader.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }

    private static boolean checkingSdk;

    // Only read metadata from the release tag. The SDK and its Java bridge ship together.
    public static void checkSdk() {
        if (checkingSdk) return;
        checkingSdk = true;
        bulletin("Python SDK · " + LocaleController.getString(R.string.Checking), false);
        int channel = NaConfig.INSTANCE.getAutoUpdateChannel().Int();
        new Thread(() -> {
            try {
                Release release = latest(channel == UpdateHelper.UPDATE_CHANNEL_BETA);
                boolean offer = false;
                if (release != null && !Boolean.FALSE.equals(isNewer(release))) {
                    JSONObject file = getJson(API + "/contents/TMessagesProj/src/main/java/app/exteraless/plugins/PluginsConstants.java?ref=" + Uri.encode(release.tag));
                    if (file == null) throw new IllegalStateException("Missing SDK metadata");
                    String source = new String(android.util.Base64.decode(file.getString("content"), android.util.Base64.DEFAULT), java.nio.charset.StandardCharsets.UTF_8);
                    Matcher version = Pattern.compile("(?m)^\\s*public static final String SDK_VERSION\\s*=\\s*\"(\\d+(?:\\.\\d+)+)\"").matcher(source);
                    if (!version.find()) throw new IllegalStateException("Missing SDK version");
                    offer = app.exteraless.plugins.PluginsController.checkVersionConstraint(
                            ">" + app.exteraless.plugins.PluginsConstants.SDK_VERSION, version.group(1));
                }
                boolean update = offer;
                AndroidUtilities.runOnUIThread(() -> {
                    checkingSdk = false;
                    if (channel != NaConfig.INSTANCE.getAutoUpdateChannel().Int()) return;
                    if (update) show(release);
                    else bulletin("Python SDK · " + LocaleController.getString(release == null
                            ? R.string.OEUpdaterNoRelease : R.string.PluginsSdkCurrent), false);
                });
            } catch (Exception e) {
                FileLog.e("GitHubUpdater: SDK check failed", e);
                AndroidUtilities.runOnUIThread(() -> {
                    checkingSdk = false;
                    bulletin(LocaleController.getString(R.string.OEUpdateCheckFailed), true);
                });
            }
        }, "gh-sdk-check").start();
    }

    public static void check(boolean force) {
        int channel = NaConfig.INSTANCE.getAutoUpdateChannel().Int();
        if (!force) {
            if (channel == UpdateHelper.UPDATE_OFF) {
                return;
            }
            if (Math.abs(System.currentTimeMillis() - lastCheck()) < AUTO_INTERVAL) {
                return;
            }
        }
        if (checking) {
            return;
        }
        checking = true;
        fetch((found, isNewer, failed) -> {
            checking = false;
            if (channel != NaConfig.INSTANCE.getAutoUpdateChannel().Int()) {
                if (NaConfig.INSTANCE.getAutoUpdateChannel().Int() != UpdateHelper.UPDATE_OFF) check(force);
                return;
            }
            boolean offer = found != null && (Boolean.TRUE.equals(isNewer) || force && isNewer == null);
            boolean skipped = isSkipped(found);
            syncFromSheet(found, isNewer, failed);
            if (offer && (force || !skipped)) {
                show(found);
            } else if (force) {
                bulletin(failed
                        ? LocaleController.getString(R.string.OEUpdateCheckFailed)
                        : LocaleController.getString(found == null ? R.string.OEUpdaterNoRelease
                                : R.string.YourVersionIsLatestNax), failed);
            }
        });
    }

    public static void fetch(CheckCallback callback) {
        final int channel = NaConfig.INSTANCE.getAutoUpdateChannel().Int();
        final boolean prerelease = channel == UpdateHelper.UPDATE_CHANNEL_BETA;
        new Thread(() -> {
            Release release = null;
            Boolean newer = null;
            boolean failed = false;
            try {
                release = latest(prerelease);
                if (release != null) {
                    newer = isNewer(release);
                }
                if (channel == NaConfig.INSTANCE.getAutoUpdateChannel().Int()) {
                    prefs().edit().putLong(KEY_LAST_CHECK, System.currentTimeMillis()).apply();
                }
            } catch (Exception e) {
                failed = true;
                FileLog.e("GitHubUpdater: check failed", e);
            }
            final Release found = release;
            final Boolean isNewer = newer;
            final boolean error = failed;
            AndroidUtilities.runOnUIThread(() -> callback.onChecked(found, isNewer, error));
        }, "gh-updater").start();
    }

    public static long lastCheck() {
        return prefs().getLong(KEY_LAST_CHECK, 0);
    }

    public static boolean isDownloading() {
        return download != null;
    }

    public static void cancelDownload() {
        Call call = download;
        if (call != null) {
            call.cancel();
        }
    }

    private static void bulletin(String text, boolean error) {
        BaseFragment fragment = LaunchActivity.getSafeLastFragment();
        if (fragment == null) {
            return;
        }
        if (error) {
            BulletinFactory.of(fragment).createErrorBulletin(text).show();
        } else {
            BulletinFactory.of(fragment).createSimpleBulletin(R.raw.done, text).show();
        }
    }

    private static JSONObject getJson(String url) throws Exception {
        Request request = new Request.Builder().url(url)
                .header("Accept", "application/vnd.github+json")
                .header("User-Agent", "exteraless")
                .build();
        try (Response response = client().newCall(request).execute()) {
            ResponseBody body = response.body();
            if (response.code() == 404) {
                return null;
            }
            if (!response.isSuccessful() || body == null) {
                throw new IllegalStateException("HTTP " + response.code());
            }
            String text = body.string();
            return text.trim().startsWith("[") ? new JSONObject().put("items", new JSONArray(text)) : new JSONObject(text);
        }
    }

    private static Release latest(boolean prerelease) throws Exception {
        JSONObject wrapper = getJson(API + "/releases?per_page=30");
        JSONArray releases = wrapper == null ? null : wrapper.optJSONArray("items");
        if (releases == null) {
            return null;
        }
        Release selected = null;
        for (int i = 0; i < releases.length(); i++) {
            JSONObject item = releases.optJSONObject(i);
            if (item == null || item.optBoolean("draft") || item.optBoolean("prerelease") && !prerelease) {
                continue;
            }
            JSONObject asset = ReleaseApks.select(item.optJSONArray("assets"), Build.SUPPORTED_ABIS);
            if (asset == null) {
                continue;
            }
            Release release = new Release();
            release.tag = item.optString("tag_name");
            release.name = item.optString("name", release.tag);
            release.body = item.optString("body", "");
            release.apkUrl = asset.optString("browser_download_url");
            release.apkName = asset.optString("name");
            release.apkSize = asset.optLong("size");
            release.apkDigest = asset.isNull("digest") ? "" : asset.optString("digest");
            release.published = parseDate(item.optString("published_at"));
            release.prerelease = item.optBoolean("prerelease");
            if (selected == null || comparePublishedReleases(release, selected) > 0) selected = release;
        }
        return selected;
    }

    private static int comparePublishedReleases(Release left, Release right) {
        int[] leftVersion = version(left.tag, left.name, left.apkName);
        int[] rightVersion = version(right.tag, right.name, right.apkName);
        if (leftVersion != null && rightVersion != null) {
            int order = compareBeta(leftVersion, rightVersion);
            if (order != 0) return order;
            int[] leftBeta = betaParts(left.tag, left.name, left.apkName);
            int[] rightBeta = betaParts(right.tag, right.name, right.apkName);
            if (leftBeta != null && rightBeta != null) {
                order = compareBeta(leftBeta, rightBeta);
                if (order != 0) return order;
            }
            if (left.prerelease != right.prerelease) return left.prerelease ? -1 : 1;
        } else if (leftVersion != null || rightVersion != null) {
            return leftVersion != null ? 1 : -1;
        }
        return Long.compare(left.published, right.published);
    }

    private static int[] version(String... sources) {
        for (String source : sources) {
            if (source == null) {
                continue;
            }
            Matcher matcher = VERSION.matcher(source);
            if (matcher.find()) {
                return new int[]{Integer.parseInt(matcher.group(1)), Integer.parseInt(matcher.group(2)), Integer.parseInt(matcher.group(3))};
            }
        }
        return null;
    }

    private static Integer compareVersion(Release release) {
        int[] remote = version(release.tag, release.name, release.apkName);
        int[] local = version(BuildVars.BUILD_VERSION_STRING);
        if (remote == null || local == null) {
            return null;
        }
        for (int i = 0; i < 3; i++) {
            if (remote[i] != local[i]) {
                return Integer.compare(remote[i], local[i]);
            }
        }
        return 0;
    }

    private static Boolean isNewer(Release release) throws Exception {
        Boolean localResult = compareReleasesLocal(release);
        if (localResult != null) {
            return localResult;
        }
        String commit = BuildConfig.BUILD_COMMIT_ID;
        if (!TextUtils.isEmpty(commit)) {
            JSONObject compare = getJson(API + "/compare/" + commit + "..." + Uri.encode(release.tag));
            if (compare != null && compare.has("ahead_by")
                    && !(release.prerelease && "identical".equals(compare.optString("status")))) {
                return compare.optInt("ahead_by", 0) > 0;
            }
        }
        if (BuildConfig.BUILD_TIMESTAMP > 0 && release.published > 0) {
            return release.published > BuildConfig.BUILD_TIMESTAMP * 1000L;
        }
        return null;
    }

    private static long parseDate(String value) {
        try {
            SimpleDateFormat format = new SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss'Z'", Locale.US);
            format.setTimeZone(TimeZone.getTimeZone("UTC"));
            return format.parse(value).getTime();
        } catch (Exception e) {
            return 0;
        }
    }

    private static void show(Release release) {
        BaseFragment fragment = LaunchActivity.getSafeLastFragment();
        Activity activity = fragment == null ? null : fragment.getParentActivity();
        if (activity == null) {
            return;
        }
        String size = release.apkSize > 0 ? AndroidUtilities.formatFileSize(release.apkSize) : "";
        StringBuilder subtitle = new StringBuilder(TextUtils.isEmpty(release.name) ? release.tag : release.name);
        String abi = ReleaseApks.label(release.apkName);
        if (!abi.isEmpty()) subtitle.append(" · ").append(abi);
        if (!size.isEmpty()) {
            subtitle.append(" · ").append(size);
        }
        String notes = TextUtils.isEmpty(release.body) ? release.tag : release.body;
        String updateText = size.isEmpty() ? LocaleController.getString(R.string.OEUpdateInstall)
                : LocaleController.formatString(R.string.OEUpdateInstallSize, size);
        final UpdateSheet sheet = new UpdateSheet(activity, fragment.getResourceProvider(), LocaleController.getString(R.string.OEUpdateTitle),
                subtitle.toString(), notes, updateText, new UpdateSheet.Delegate() {
            @Override
            public void onUpdate(UpdateSheet self) {
                self.setDownloading(true);
                download(activity, release, new DownloadListener() {
                    @Override
                    public void onProgress(long done, long total) {
                        self.setProgress(done, total);
                    }

                    @Override
                    public void onFinished(boolean success, boolean canceled) {
                        if (success) {
                            self.finishDownload();
                        } else if (!canceled) {
                            self.setDownloading(false);
                        }
                    }
                });
            }

            @Override
            public void onSkip() {
                prefs().edit().putString(KEY_SKIPPED, release.tag).apply();
                if (pending != null && TextUtils.equals(pending.tag, release.tag)) {
                    setPending(null);
                } else {
                    notifyListeners();
                }
            }

            @Override
            public void onCancelDownload() {
                cancelDownload();
            }
        });
        if (isDownloading()) {
            // окно открыли заново, пока скачивание идёт: показываем его ход и следим за ним
            sheet.setDownloading(true);
            sheet.setProgress(dlDone, dlTotal);
            final Runnable watcher = () -> {
                if (!isDownloading()) {
                    sheet.finishDownload();
                } else {
                    sheet.setProgress(dlDone, dlTotal);
                }
            };
            addPendingListener(watcher);
            sheet.setOnClosed(() -> removePendingListener(watcher));
        }
        sheet.show();
    }

    public static void download(Activity activity, Release release, DownloadListener listener) {
        if (download != null) {
            return;
        }
        File dir = new File(activity.getCacheDir(), "updates");
        if (!dir.exists() && !dir.mkdirs()) {
            bulletin(LocaleController.getString(R.string.OEUpdateDownloadFailed), true);
            listener.onFinished(false, false);
            return;
        }
        File[] old = dir.listFiles();
        if (old != null) {
            for (File file : old) {
                file.delete();
            }
        }
        File target = new File(dir, release.apkName.replaceAll("[^A-Za-z0-9._-]", "_"));
        Call call = client().newCall(new Request.Builder().url(release.apkUrl)
                .header("User-Agent", "exteraless").build());
        download = call;
        downloadingRelease = release;
        new Thread(() -> {
            boolean ok = false;
            try (Response response = call.execute()) {
                ResponseBody body = response.body();
                if (!response.isSuccessful() || body == null) {
                    throw new IllegalStateException("HTTP " + response.code());
                }
                long total = release.apkSize > 0 ? release.apkSize : body.contentLength();
                MessageDigest digest = TextUtils.isEmpty(release.apkDigest) ? null : MessageDigest.getInstance("SHA-256");
                try (InputStream input = body.byteStream(); OutputStream output = new FileOutputStream(target)) {
                    byte[] buffer = new byte[64 * 1024];
                    long done = 0;
                    int lastPercent = -1;
                    int read;
                    while ((read = input.read(buffer)) > 0) {
                        done += read;
                        if (total > 0 && done > total) throw new IOException("Oversized release APK");
                        if (digest != null) digest.update(buffer, 0, read);
                        output.write(buffer, 0, read);
                        if (total > 0) {
                            int percent = (int) (done * 100 / total);
                            if (percent != lastPercent) {
                                lastPercent = percent;
                                final long doneBytes = done;
                                dlDone = doneBytes;
                                dlTotal = total;
                                AndroidUtilities.runOnUIThread(() -> {
                                    listener.onProgress(doneBytes, total);
                                    notifyListeners();
                                });
                            }
                        }
                    }
                    if (done == 0 || total > 0 && done != total) throw new IOException("Incomplete release APK");
                    if (digest != null && !release.apkDigest.equalsIgnoreCase("sha256:" + Utilities.bytesToHex(digest.digest()))) {
                        throw new IOException("Release APK digest mismatch");
                    }
                }
                ok = !call.isCanceled();
            } catch (Exception e) {
                if (!call.isCanceled()) {
                    FileLog.e("GitHubUpdater: download failed", e);
                }
            }
            final boolean success = ok;
            AndroidUtilities.runOnUIThread(() -> {
                download = null;
                dlDone = 0;
                dlTotal = 0;
                notifyListeners();
                if (success) {
                    listener.onFinished(true, false);
                    install(activity, target);
                } else {
                    target.delete();
                    listener.onFinished(false, call.isCanceled());
                    if (!call.isCanceled()) {
                        bulletin(LocaleController.getString(R.string.OEUpdateDownloadFailed), true);
                    }
                }
            });
        }, "gh-updater-download").start();
    }

    private static void install(Activity activity, File file) {
        try {
            Intent intent = new Intent(Intent.ACTION_VIEW);
            intent.setFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_ACTIVITY_NEW_TASK);
            intent.setDataAndType(FileProvider.getUriForFile(activity, ApplicationLoader.getApplicationId() + ".provider", file),
                    "application/vnd.android.package-archive");
            activity.startActivity(intent);
        } catch (Exception e) {
            FileLog.e(e);
            bulletin(LocaleController.getString(R.string.OEUpdateDownloadFailed), true);
        }
    }
}
