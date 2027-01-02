package tw.nekomimi.nekogram.helpers;

import static org.telegram.messenger.AndroidUtilities.dp;
import static org.telegram.messenger.LocaleController.getString;

import android.annotation.SuppressLint;
import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.widget.LinearLayout;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonPrimitive;
import com.radolyn.ayugram.messages.AyuSavePreferences;
import com.radolyn.ayugram.utils.AyuGhostPreferences;

import org.json.JSONException;
import org.json.JSONObject;
import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.ApplicationLoader;
import org.telegram.messenger.LocaleController;
import org.telegram.messenger.PushListenerController;
import org.telegram.messenger.R;
import org.telegram.ui.ActionBar.AlertDialog;
import org.telegram.ui.ActionBar.Theme;
import org.telegram.ui.Cells.CheckBoxCell;
import org.telegram.ui.Components.LayoutHelper;
import org.telegram.ui.LaunchActivity;

import java.io.File;
import java.util.ArrayList;
import java.util.Date;
import java.util.HashMap;
import java.util.Map;
import java.util.function.Function;

import app.heartgram.settings.PortablePreferences;
import kotlin.text.StringsKt;
import tw.nekomimi.nekogram.DialogConfig;
import tw.nekomimi.nekogram.NekoConfig;
import tw.nekomimi.nekogram.NekoXConfig;
import tw.nekomimi.nekogram.config.ConfigItem;
import tw.nekomimi.nekogram.utils.AlertUtil;
import tw.nekomimi.nekogram.utils.FileUtil;
import tw.nekomimi.nekogram.utils.GsonUtil;
import tw.nekomimi.nekogram.utils.ShareUtil;
import xyz.nextalone.nagram.NaConfig;
import xyz.nextalone.nagram.helper.BookmarksHelper;
import xyz.nextalone.nagram.helper.LocalPeerColorHelper;
import xyz.nextalone.nagram.helper.LocalPremiumStatusHelper;

public final class SettingsBackupHelper {
    public static String backupSettingsJson(boolean isCloud, int indentSpaces) throws JSONException {
        return backupSettingsJson(isCloud, indentSpaces, false);
    }

    public static String backupSettingsJson(boolean isCloud, int indentSpaces, boolean includeApiKeys) throws JSONException {

        JSONObject configJson = new JSONObject();

        ArrayList<String> userconfig = new ArrayList<>();
        userconfig.add("saveIncomingPhotos");
        userconfig.add("passcodeHash");
        userconfig.add("passcodeType");
        userconfig.add("passcodeHash");
        userconfig.add("autoLockIn");
        userconfig.add("useFingerprint");
        spToJSON("userconfing", configJson, userconfig::contains, isCloud);

        ArrayList<String> mainconfig = new ArrayList<>();
        mainconfig.add("saveToGallery");
        mainconfig.add("autoplayGifs");
        mainconfig.add("autoplayVideo");
        mainconfig.add("mapPreviewType");
        mainconfig.add("raiseToSpeak");
        mainconfig.add("customTabs");
        mainconfig.add("directShare");
        mainconfig.add("shuffleMusic");
        mainconfig.add("playOrderReversed");
        mainconfig.add("inappCamera");
        mainconfig.add("repeatMode");
        mainconfig.add("fontSize");
        mainconfig.add("bubbleRadius");
        mainconfig.add("ivFontSize");
        mainconfig.add("allowBigEmoji");
        mainconfig.add("streamMedia");
        mainconfig.add("saveStreamMedia");
        mainconfig.add("smoothKeyboard");
        mainconfig.add("pauseMusicOnRecord");
        mainconfig.add("streamAllVideo");
        mainconfig.add("streamMkv");
        mainconfig.add("suggestStickers");
        mainconfig.add("sortContactsByName");
        mainconfig.add("sortFilesByName");
        mainconfig.add("noSoundHintShowed");
        mainconfig.add("directShareHash");
        mainconfig.add("useThreeLinesLayout");
        mainconfig.add("archiveHidden");
        mainconfig.add("distanceSystemType");
        mainconfig.add("loopStickers");
        mainconfig.add("keepMedia");
        mainconfig.add("noStatusBar");
        mainconfig.add("lastKeepMediaCheckTime");
        mainconfig.add("searchMessagesAsListHintShows");
        mainconfig.add("searchMessagesAsListUsed");
        mainconfig.add("stickersReorderingHintUsed");
        mainconfig.add("textSelectionHintShows");
        mainconfig.add("scheduledOrNoSoundHintShows");
        mainconfig.add("lockRecordAudioVideoHint");
        mainconfig.add("disableVoiceAudioEffects");
        mainconfig.add("chatSwipeAction");
        mainconfig.add("ChatSwipeAction");
        mainconfig.add("fons_size");
        mainconfig.add("mediaColumnsCount");
        mainconfig.add("chat_blur");
        mainconfig.add("disable_blur");
        mainconfig.add("view_animations");
        mainconfig.add("audio_recorder_noise_suppression");
        mainconfig.add("header_done_button_style");
        mainconfig.add("header_done_button_shape");
        mainconfig.add("round_video_camera_resolution");
        mainconfig.add("round_video_frame_rate");
        mainconfig.add("round_video_video_bitrate");
        mainconfig.add("round_video_composition");

        if (!isCloud) mainconfig.add("theme");
        mainconfig.add("selectedAutoNightType");
        mainconfig.add("autoNightScheduleByLocation");
        mainconfig.add("autoNightBrighnessThreshold");
        mainconfig.add("autoNightDayStartTime");
        mainconfig.add("autoNightDayEndTime");
        mainconfig.add("autoNightSunriseTime");
        mainconfig.add("autoNightCityName");
        mainconfig.add("autoNightSunsetTime");
        mainconfig.add("autoNightLocationLatitude3");
        mainconfig.add("autoNightLocationLongitude3");
        mainconfig.add("autoNightLastSunCheckDay");

        mainconfig.add("lang_code");

        mainconfig.add("web_restricted_domains2");

        spToJSON("mainconfig", configJson, mainconfig::contains);
        if (!isCloud) spToJSON("themeconfig", configJson, null);
        spToJSON("nkmrcfg", configJson, null, includeApiKeys);
        spToJSON("exteraconfig", configJson, null, includeApiKeys);
        spToJSON("exteraless_notifications", configJson, null, includeApiKeys);
        spToJSON("exteraless_badges", configJson, key -> !"badges".equals(key) && !"cache".equals(key), includeApiKeys);
        spToJSON("exteraless_updater", configJson, key -> "hide_banner".equals(key) || "skipped_tag".equals(key), includeApiKeys);
        spToJSON("exteraless_plugin_grants", configJson, null, includeApiKeys);
        spToJSON("systemConfig", configJson, key -> "logsEnabled".equals(key), includeApiKeys);
        if (!isCloud && includeApiKeys) {
            exportCustomApi(configJson, ApplicationLoader.applicationContext
                    .getSharedPreferences("nekox_config", Context.MODE_PRIVATE).getAll());
        }
        var portable = PortablePreferences.exportValues(app.heartgram.HeartGramPrefs.prefs().getAll());
        configJson.put(PortablePreferences.SECTION, new JSONObject(portable));
        spToJSON("aiConfig", configJson, key -> !"history".equals(key) && (includeApiKeys || (!key.contains("Secret") && !key.contains("Key"))), includeApiKeys);
        if (!isCloud) {
            JSONObject faveStickers = app.exteraless.utils.FaveStickersBackup.export();
            if (faveStickers != null) {
                configJson.put(app.exteraless.utils.FaveStickersBackup.KEY, faveStickers);
            }
        }

        return configJson.toString(indentSpaces);
    }

    // Existing settings-format sections only. Never let a user-supplied JSON
    // object name pick an account, player history, auth or other private store.
    private static final java.util.Set<String> IMPORTABLE_SECTIONS = java.util.Set.of(
            "userconfing", "mainconfig", "themeconfig", "nkmrcfg", "exteraconfig",
            "exteraless_notifications", "exteraless_badges", "exteraless_updater",
            "exteraless_plugin_grants", "systemConfig", "nekox_config", "aiConfig"
    );

    private static void spToJSON(String sp, JSONObject object, Function<String, Boolean> filter) throws JSONException {
        spToJSON(sp, object, filter, true);
    }

    private static void spToJSON(String sp, JSONObject object, Function<String, Boolean> filter, boolean includeApiKeys) throws JSONException {
        SharedPreferences preferences = ApplicationLoader.applicationContext.getSharedPreferences(sp, Activity.MODE_PRIVATE);
        JSONObject jsonConfig = new JSONObject();
        for (Map.Entry<String, ?> entry : preferences.getAll().entrySet()) {
            String key = entry.getKey();
            if ("nkmrcfg".equals(sp) && isDeviceSpecificPushKey(key)) {
                continue;
            }
            if (!includeApiKeys && (key.endsWith("Key") || key.contains("Token") || key.contains("AccountID"))) {
                continue;
            }
            if (filter != null && !filter.apply(key)) {
                continue;
            }
            if (entry.getValue() instanceof java.util.Set<?>) {
                org.json.JSONArray arr = new org.json.JSONArray();
                for (Object item : (java.util.Set<?>) entry.getValue()) {
                    if (item instanceof String) {
                        arr.put(item);
                    }
                }
                jsonConfig.put(key, arr);
                continue;
            }
            if (entry.getValue() instanceof Long) {
                key = key + "_long";
            } else if (entry.getValue() instanceof Float) {
                key = key + "_float";
            }
            jsonConfig.put(key, entry.getValue());
        }
        object.put(sp, jsonConfig);
    }

    // The selector and credentials are one setting. A keyless backup must leave
    // the receiving device's API selection intact, even when restoring old files.
    private static boolean validCustomApi(int mode, int id, String hash) {
        return mode == NekoXConfig.API_TYPE_CUSTOM && id > 0 && hash.matches("[0-9a-fA-F]{32}");
    }

    private static void exportCustomApi(JSONObject root, Map<String, ?> prefs) throws JSONException {
        if (prefs.get("custom_api") instanceof Integer mode
                && prefs.get("custom_app_id") instanceof Integer id
                && prefs.get("custom_app_hash") instanceof String hash && validCustomApi(mode, id, hash)) {
            JSONObject api = new JSONObject();
            api.put("custom_api", mode);
            api.put("custom_app_id", id);
            api.put("custom_app_hash", hash);
            root.put("nekox_config", api);
        }
    }

    private static void importCustomApi(JsonObject api, SharedPreferences.Editor editor) {
        if (!(api.get("custom_api") instanceof JsonPrimitive mode) || !mode.isNumber()
                || !(api.get("custom_app_id") instanceof JsonPrimitive id) || !id.isNumber()
                || !(api.get("custom_app_hash") instanceof JsonPrimitive hash) || !hash.isString()) return;
        try {
            int type = Integer.parseInt(mode.getAsString());
            int appId = Integer.parseInt(id.getAsString());
            if (validCustomApi(type, appId, hash.getAsString())) {
                editor.putInt("custom_api", type).putInt("custom_app_id", appId)
                        .putString("custom_app_hash", hash.getAsString());
            }
        } catch (NumberFormatException ignored) {
            // Fractional or out-of-range values are not valid API identifiers.
        }
    }

    public static void importSettings(Context context, File settingsFile) {
        AlertUtil.showConfirm(context,
                getString(R.string.ImportSettingsAlert),
                R.drawable.msg_photo_settings_solar,
                getString(R.string.Import),
                true,
                () -> importSettingsConfirmed(context, settingsFile));
    }

    public static void importSettingsConfirmed(Context context, File settingsFile) {
        try {
            JsonObject configJson = GsonUtil.toJsonObject(FileUtil.readUtf8String(settingsFile));
            importSettings(configJson);

            AlertDialog restart = new AlertDialog(context, 0);
            restart.setTitle(getString(R.string.NagramX));
            restart.setMessage(getString(R.string.RestartAppToTakeEffect));
            restart.setPositiveButton(getString(R.string.OK), (__, ___) -> AppRestartHelper.triggerRebirth(context, new Intent(context, LaunchActivity.class)));
            restart.show();
        } catch (Exception e) {
            AlertUtil.showSimpleAlert(context, e);
        }
    }

    @SuppressLint("ApplySharedPref")
    public static void importSettings(JsonObject configJson) throws JSONException {
        try {
            NaConfig.INSTANCE.init();
            app.exteraless.OpenExteraConfig.init();
            app.exteraless.chats.ChatsConfig.init();
            app.exteraless.icons.IconPacksConfig.init();
            app.exteraless.glyph.GlyphConfig.init();
            app.exteraless.pillstack.PillStackConfig.init();
            app.exteraless.utils.UtilsConfig.init();
            app.exteraless.appearance.AppearanceConfig.init();
            app.exteraless.general.GeneralConfig.init();
        } catch (Throwable ignore) {
        }
        Map<String, Integer> configTypes = new HashMap<>();
        try {
            configTypes.putAll(NekoConfig.getConfigTypes());
            configTypes.putAll(NaConfig.INSTANCE.getConfigTypes());
        } catch (Throwable ignore) {
        }
        try {
            configTypes.putAll(app.exteraless.OpenExteraConfig.getConfigTypes());
            configTypes.putAll(app.exteraless.chats.ChatsConfig.getConfigTypes());
            configTypes.putAll(app.exteraless.icons.IconPacksConfig.getConfigTypes());
            configTypes.putAll(app.exteraless.glyph.GlyphConfig.getConfigTypes());
            configTypes.putAll(app.exteraless.pillstack.PillStackConfig.getConfigTypes());
            configTypes.putAll(app.exteraless.utils.UtilsConfig.getConfigTypes());
            configTypes.putAll(app.exteraless.appearance.AppearanceConfig.getConfigTypes());
            configTypes.putAll(app.exteraless.general.GeneralConfig.getConfigTypes());
        } catch (Throwable ignore) {
        }
        String[] preservePrefixes = {
                AyuGhostPreferences.ghostReadExclusionPrefix,
                AyuGhostPreferences.ghostTypingExclusionPrefix,
                AyuSavePreferences.saveExclusionPrefix,
                AyuSavePreferences.saveEditedExclusionPrefix,
                LocalNameHelper.chatNameOverridePrefix,
                LocalNameHelper.userNameOverridePrefix,
                DialogConfig.customForumTabPrefix,
                LocalPeerColorHelper.KEY_PREFIX,
                LocalPremiumStatusHelper.KEY_PREFIX,
                BookmarksHelper.KEY_PREFIX
        };

        for (Map.Entry<String, JsonElement> element : configJson.entrySet()) {
            String spName = element.getKey();
            if (!IMPORTABLE_SECTIONS.contains(spName) || !element.getValue().isJsonObject()) {
                continue;
            }
            SharedPreferences preferences = ApplicationLoader.applicationContext.getSharedPreferences(spName, Activity.MODE_PRIVATE);
            SharedPreferences.Editor editor = preferences.edit();
            if ("nekox_config".equals(spName)) {
                importCustomApi(element.getValue().getAsJsonObject(), editor);
                editor.commit();
                continue;
            }
            for (Map.Entry<String, JsonElement> config : ((JsonObject) element.getValue()).entrySet()) {
                String key = config.getKey();
                if ("nkmrcfg".equals(spName) && isDeviceSpecificPushKey(key)) {
                    continue;
                }
                if ("mainconfig".equals(spName) && ("rounddual_available".equals(key)
                        || "rounddual_available_long".equals(key) || "rounddual_available_float".equals(key))) {
                    continue;
                }
                if (config.getValue().isJsonArray()) {
                    java.util.LinkedHashSet<String> set = new java.util.LinkedHashSet<>();
                    for (JsonElement el : config.getValue().getAsJsonArray()) {
                        if (el != null && el.isJsonPrimitive() && el.getAsJsonPrimitive().isString()) {
                            set.add(el.getAsString());
                        }
                    }
                    editor.putStringSet(key, set);
                    continue;
                }
                if (!config.getValue().isJsonPrimitive()) {
                    continue;
                }
                JsonPrimitive value = config.getValue().getAsJsonPrimitive();
                if ("nkmrcfg".equals(spName)) {
                    boolean shouldSkip = true;
                    for (String prefix : preservePrefixes) {
                        if (key.startsWith(prefix)) {
                            shouldSkip = false;
                            break;
                        }
                    }
                    if (shouldSkip) {
                        String actualKey = key;
                        if (key.endsWith("_long")) {
                            actualKey = StringsKt.substringBeforeLast(key, "_long", key);
                        } else if (key.endsWith("_float")) {
                            actualKey = StringsKt.substringBeforeLast(key, "_float", key);
                        }
                        Integer type = configTypes.get(actualKey);
                        shouldSkip = type == null || !isCompatibleConfigValue(key, value, type);
                    }
                    if (shouldSkip) {
                        continue;
                    }
                }
                if (value.isBoolean()) {
                    editor.putBoolean(key, value.getAsBoolean());
                } else if (value.isNumber()) {
                    boolean isLong = false;
                    boolean isFloat = false;
                    if (key.endsWith("_long")) {
                        key = StringsKt.substringBeforeLast(key, "_long", key);
                        isLong = true;
                    } else if (key.endsWith("_float")) {
                        key = StringsKt.substringBeforeLast(key, "_float", key);
                        isFloat = true;
                    }
                    if (isLong) {
                        editor.putLong(key, value.getAsLong());
                    } else if (isFloat) {
                        editor.putFloat(key, value.getAsFloat());
                    } else {
                        editor.putInt(key, value.getAsInt());
                    }
                } else {
                    editor.putString(key, value.getAsString());
                }
            }
            editor.commit();
        }
        app.exteraless.utils.FaveStickersBackup.restore(configJson.get(app.exteraless.utils.FaveStickersBackup.KEY));
        int portableRestored = PortablePreferences.apply(
                app.heartgram.HeartGramPrefs.prefs(), configJson.get(PortablePreferences.SECTION));
        reloadAllConfigs();
        if (portableRestored > 0) AndroidUtilities.runOnUIThread(MonetHelper::refreshPalette);
        PushListenerController.reconcilePushRegistration();
    }

    private static void reloadAllConfigs() {
        try {
            org.telegram.messenger.SharedConfig.loadConfig();
        } catch (Throwable ignore) {
        }
        try {
            NekoConfig.loadConfig(true);
            NaConfig.INSTANCE.loadConfig(true);
            app.exteraless.OpenExteraConfig.loadConfig(true);
            app.exteraless.chats.ChatsConfig.loadConfig(true);
            app.exteraless.icons.IconPacksConfig.loadConfig(true);
            app.exteraless.glyph.GlyphConfig.loadConfig(true);
            app.exteraless.pillstack.PillStackConfig.loadConfig(true);
            app.exteraless.utils.UtilsConfig.loadConfig(true);
            app.exteraless.appearance.AppearanceConfig.loadConfig(true);
            app.exteraless.general.GeneralConfig.loadConfig(true);
        } catch (Throwable ignore) {
        }
        try {
            app.heartgram.animations.MediaGlow.refreshEnabled();
            MonetHelper.invalidateCache();
            com.exteragram.messenger.ExteraConfig.reloadConfig();
            org.telegram.messenger.ApplicationLoader.startPushService();
        } catch (Throwable ignore) {
        }
        try {
            org.telegram.messenger.NotificationCenter.getGlobalInstance().postNotificationName(org.telegram.messenger.NotificationCenter.reloadInterface);
            int account = org.telegram.messenger.UserConfig.selectedAccount;
            org.telegram.messenger.NotificationCenter.getInstance(account).postNotificationName(org.telegram.messenger.NotificationCenter.mainUserInfoChanged);
            org.telegram.messenger.NotificationCenter.getInstance(account).postNotificationName(org.telegram.messenger.NotificationCenter.dialogFiltersUpdated);
            org.telegram.messenger.NotificationCenter.getInstance(account).postNotificationName(org.telegram.messenger.NotificationCenter.dialogsNeedReload, true);
        } catch (Throwable ignore) {
        }
    }

    private static boolean isCompatibleConfigValue(String key, JsonPrimitive value, int type) {
        if (key.equals(NaConfig.INSTANCE.getPushServiceType().getKey())) {
            return value.isNumber() && value.getAsInt() >= 0 && value.getAsInt() <= 3;
        }
        if (type == ConfigItem.configTypeBool || type == ConfigItem.configTypeBoolLinkInt) {
            return value.isBoolean();
        }
        if (type == ConfigItem.configTypeInt) {
            return value.isNumber() && !key.endsWith("_long") && !key.endsWith("_float");
        }
        if (type == ConfigItem.configTypeLong) {
            return value.isNumber() && key.endsWith("_long");
        }
        if (type == ConfigItem.configTypeFloat) {
            return value.isNumber() && key.endsWith("_float");
        }
        return value.isString();
    }

    public static void backupSettings(Context context, Theme.ResourcesProvider resourceProvider) {
        if (context == null) return;

        AlertDialog.Builder builder = new AlertDialog.Builder(context);
        builder.setTitle(getString(R.string.BackupSettings));

        LinearLayout linearLayout = new LinearLayout(context);
        linearLayout.setOrientation(LinearLayout.VERTICAL);

        CheckBoxCell checkBoxCell = new CheckBoxCell(context, CheckBoxCell.TYPE_CHECK_BOX_DEFAULT, resourceProvider);
        checkBoxCell.setBackground(Theme.getSelectorDrawable(false));
        checkBoxCell.setText(getString(R.string.ExportSettingsIncludeApiKeys), "", false, false);
        checkBoxCell.setPadding(LocaleController.isRTL ? dp(16) : dp(8), 0, LocaleController.isRTL ? dp(8) : dp(16), 0);
        checkBoxCell.setOnClickListener(v -> {
            CheckBoxCell cell = (CheckBoxCell) v;
            cell.setChecked(!cell.isChecked(), true);
        });
        linearLayout.addView(checkBoxCell, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, 48));

        builder.setView(linearLayout);
        builder.setPositiveButton(getString(R.string.ExportTheme), (dialog, which) -> {
            boolean includeApiKeys = checkBoxCell.isChecked();
            try {
                String ts = new java.text.SimpleDateFormat("yyyy-MM-dd_HH-mm-ss", java.util.Locale.US).format(new Date());
                File cacheFile = new File(AndroidUtilities.getCacheDir(), "HeartGram-" + ts + ".nekox-settings.json");
                FileUtil.writeUtf8String(SettingsBackupHelper.backupSettingsJson(false, 4, includeApiKeys), cacheFile);
                ShareUtil.shareFile(context, cacheFile);
            } catch (Exception e) {
                AlertUtil.showSimpleAlert(context, e);
            }
        });
        builder.setNegativeButton(getString(R.string.Cancel), null);
        builder.show();
    }

    private static boolean isDeviceSpecificPushKey(String key) {
        return key.equals(NaConfig.INSTANCE.getPushServiceTypeUnifiedSimple().getKey())
                || key.equals(NaConfig.INSTANCE.getPushServiceTypeUnifiedWebPushPrivateKey().getKey())
                || key.equals(NaConfig.INSTANCE.getPushServiceTypeUnifiedWebPushPublicKey().getKey())
                || key.equals(NaConfig.INSTANCE.getPushServiceTypeUnifiedWebPushAuthSecret().getKey());
    }
}
