package app.exteraless.plugins;

import android.app.Activity;
import android.content.Context;
import android.database.Cursor;
import android.net.Uri;
import android.provider.OpenableColumns;
import android.text.TextUtils;
import android.widget.Toast;

import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.FileLoader;
import org.telegram.messenger.MessageObject;
import org.telegram.messenger.UserConfig;
import org.telegram.messenger.LocaleController;
import org.telegram.messenger.R;
import org.telegram.ui.ActionBar.AlertDialog;

import java.io.File;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;

import app.exteraless.plugins.ui.PluginInstallBottomSheet;
import app.exteraless.plugins.ui.PluginPermissionsActivity;
import app.exteraless.plugins.ui.components.PluginAiReview;
import app.exteraless.plugins.ui.components.PluginFileViewer;
import com.exteragram.messenger.plugins.ui.components.InstallPluginBottomSheet.PluginInstallParams;
import java.util.Map;

/**
 * Установка плагина из файла, открытого снаружи: тап по .plugin в чате, файловый
 * менеджер, «Поделиться».
 *
 * Раньше такого пути не было вовсе — система показывала обычный выбор
 * приложения, и поставить плагин было неоткуда, кроме как через
 * «Установить из файла» в настройках. exteraGram объявляет intent-filter на
 * {@code .plugin} и разбирает интент в IntentsController; здесь то же самое,
 * только точка входа — {@code LaunchActivity.handleIntent}.
 */
public final class PluginInstallHelper {

    /** Расширения, которые движок умеет ставить. */
    private static final String[] EXTENSIONS = {
            PluginsConstants.PLUGIN_EXT,       // .plugin
            PluginsConstants.PLUGIN_EXT_ELYX,  // .elyx
            PluginsConstants.PLUGIN_EXT_EAF,   // .eaf
    };

    private PluginInstallHelper() {
    }

    /** Расширение файла из ссылки: сперва имя из ContentResolver, потом сам путь. */
    private static String extensionOf(Context context, Uri uri) {
        String name = null;
        try (Cursor cursor = context.getContentResolver().query(uri, null, null, null, null)) {
            if (cursor != null && cursor.moveToFirst()) {
                int index = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME);
                if (index >= 0) {
                    name = cursor.getString(index);
                }
            }
        } catch (Throwable ignored) {
            // content://-провайдер может не отдавать метаданные — упадём на путь.
        }
        if (TextUtils.isEmpty(name)) {
            name = uri.getLastPathSegment();
        }
        if (TextUtils.isEmpty(name)) {
            return null;
        }
        name = name.toLowerCase(Locale.ROOT);
        for (String ext : EXTENSIONS) {
            if (name.endsWith(ext)) {
                return ext;
            }
        }
        return null;
    }

    /** Похоже ли содержимое ссылки на файл плагина. */
    public static boolean isPluginUri(Context context, Uri uri) {
        return context != null && uri != null && extensionOf(context, uri) != null;
    }

    /**
     * Тап по документу в чате или в общих файлах.
     *
     * Обязан вызываться ДО встроенного просмотрщика: в этом форке
     * {@code MarkdownUtils} регистрирует {@code .plugin} как исходник Python
     * ({@code addLanguage("python", "py", "pyw", "plugin")}), поэтому файл
     * плагина открывался в подсветке кода, и установить его было неоткуда.
     * У exteraGram порядок такой же — {@code isPlugin} проверяется раньше
     * {@code canPreviewDocument} и {@code MarkdownParser.isMarkdown}
     * (SharedMediaLayout.java:7999).
     *
     * @return true, если сообщение содержит плагин и показан диалог установки.
     */
    private static final String WRITTEN_DIALOGS_KEY = "plugins_written_dialogs";
    private static final java.util.Set<String> writtenDialogs = java.util.Collections.synchronizedSet(new java.util.HashSet<>());

    public static void markDialogWritten(int account, long dialogId) {
        if (dialogId == 0) {
            return;
        }
        String key = account + ":" + dialogId;
        if (!writtenDialogs.add(key)) {
            return;
        }
        android.content.SharedPreferences prefs = PluginsController.getInstance().getPreferences();
        if (prefs != null) {
            java.util.Set<String> stored = new java.util.HashSet<>(prefs.getStringSet(WRITTEN_DIALOGS_KEY, java.util.Collections.emptySet()));
            stored.add(key);
            prefs.edit().putStringSet(WRITTEN_DIALOGS_KEY, stored).apply();
        }
    }

    private static boolean isDialogWrittenOrExempt(int account, MessageObject message) {
        if (message == null || message.isOutOwner()) {
            return true;
        }
        if (app.heartgram.badges.HeartGramBadges.isTrustedMessage(message)) {
            return true;
        }
        long dialogId = message.getDialogId();
        if (dialogId == 0 || dialogId == UserConfig.getInstance(account).getClientUserId()) {
            return true;
        }
        org.telegram.messenger.MessagesController mc = org.telegram.messenger.MessagesController.getInstance(account);
        if (dialogId < 0) {
            org.telegram.tgnet.TLRPC.Chat chat = mc.getChat(-dialogId);
            if (chat != null && org.telegram.messenger.ChatObject.isChannel(chat) && !chat.megagroup
                    && !org.telegram.messenger.ChatObject.canSendMessages(chat)) {
                return true;
            }
        }
        String key = account + ":" + dialogId;
        if (writtenDialogs.contains(key)) {
            return true;
        }
        android.content.SharedPreferences prefs = PluginsController.getInstance().getPreferences();
        if (prefs != null) {
            java.util.Set<String> stored = prefs.getStringSet(WRITTEN_DIALOGS_KEY, null);
            if (stored != null && stored.contains(key)) {
                writtenDialogs.addAll(stored);
                return true;
            }
        }
        org.telegram.tgnet.TLRPC.Dialog dialog = mc.getDialog(dialogId);
        return dialog != null && dialog.read_outbox_max_id > 0;
    }

    public static boolean handleMessageTap(Activity activity, MessageObject message) {
        if (activity == null || message == null) {
            return false;
        }
        String name = message.getDocumentName();
        if (name == null) {
            return false;
        }
        String lower = name.toLowerCase(Locale.ROOT);
        boolean isPlugin = false;
        for (String ext : EXTENSIONS) {
            if (lower.endsWith(ext)) {
                isPlugin = true;
                break;
            }
        }
        if (!isPlugin) {
            return false;
        }
        File file = FileLoader.getInstance(UserConfig.selectedAccount)
                .getPathToMessage(message.messageOwner);
        if (file == null || !file.exists() || file.length() == 0) {
            // Ещё не скачан — пусть отработает штатная загрузка.
            return false;
        }
        final int account = UserConfig.selectedAccount;
        if (!isDialogWrittenOrExempt(account, message)) {
            AndroidUtilities.runOnUIThread(() -> {
                if (!activity.isFinishing()) {
                    new AlertDialog.Builder(activity)
                            .setTitle(LocaleController.getString(R.string.PluginsReplyRequiredTitle))
                            .setMessage(LocaleController.getString(R.string.PluginsReplyRequiredMessage))
                            .setPositiveButton(LocaleController.getString(R.string.OK), null)
                            .show();
                }
            });
            return true;
        }
        final boolean trusted = app.heartgram.badges.HeartGramBadges.isTrustedMessage(message);
        AndroidUtilities.runOnUIThread(() -> confirmFile(activity,
                () -> new java.io.FileInputStream(file), name, trusted));
        return true;
    }

    /**
     * Обработать открытие файла плагина.
     *
     * @return true, если ссылка вела на плагин и обработка взята на себя.
     */
    public static boolean handleViewIntent(Activity activity, Uri uri) {
        if (activity == null || uri == null) {
            return false;
        }
        String ext = extensionOf(activity, uri);
        if (ext == null) {
            return false;
        }
        AndroidUtilities.runOnUIThread(() -> confirmFile(activity, () -> {
            if ("file".equals(uri.getScheme()) && uri.getPath() != null) {
                return new java.io.FileInputStream(uri.getPath());
            }
            return activity.getContentResolver().openInputStream(uri);
        }, ext, false));
        return true;
    }

    public static void confirmAndInstall(Activity activity, File file) {
        if (file != null) confirmFile(activity, () -> new java.io.FileInputStream(file), file.getName(), false);
    }

    public static void confirmAndInstall(Activity activity, PluginInstallParams params) {
        // Only a message verified in handleMessageTap can confer sender trust.
        if (params != null) confirmAndInstall(activity, params.toFile());
    }

    private static void confirmFile(Activity activity, PluginInstallSnapshot.Opener source,
                                    String name, boolean trusted) {
        if (activity == null || activity.isFinishing() || activity.isDestroyed()) return;
        PluginsController controller = PluginsController.getInstance();
        if (!controller.isEngineEnabled()) {
            // Не отказываем молча: движок выключен по умолчанию, и пользователю
            // иначе неоткуда узнать, где его включить.
            new AlertDialog.Builder(activity)
                    .setTitle(LocaleController.getString(R.string.PluginsInstallTitle))
                    .setMessage(LocaleController.getString(R.string.PluginsEngineDisabledHint))
                    .setPositiveButton(LocaleController.getString(R.string.PluginsEngineEnableAndInstall),
                            (dialog, which) -> {
                                controller.setEngineEnabled(true);
                                confirmFile(activity, source, name, trusted);
                            })
                    .setNegativeButton(LocaleController.getString(R.string.Cancel), null)
                    .show();
            return;
        }
        controller.prepareInstall(source, name, (snapshot, plugin) -> {
            if (snapshot == null || plugin == null || plugin.loadError != null) {
                if (snapshot != null) snapshot.close();
                AndroidUtilities.runOnUIThread(() -> {
                    if (activity.isFinishing() || activity.isDestroyed()) return;
                    showError(activity, plugin == null ? LocaleController.getString(R.string.PluginsInstallReadError)
                            : humanError(plugin.loadError, plugin.id), plugin == null ? null : plugin.loadDebug);
                });
                return;
            }
            final PluginCapabilityScan.ScanResult scan = PluginCapabilityScan.scanResult(snapshot.file);
            final Map<String, List<String>> offered = offeredPermissions(plugin, scan.capabilities());
            final boolean viewSource = PluginFileViewer.canOpen(snapshot.file);
            final boolean review = viewSource || PluginAiReview.canReview(snapshot.file);
            AndroidUtilities.runOnUIThread(() -> {
                if (activity.isFinishing() || activity.isDestroyed()) {
                    snapshot.close();
                    return;
                }
                PluginInstallParams params = new PluginInstallParams(snapshot.file.getAbsolutePath(), trusted);
                PluginInstallBottomSheet sheet = new PluginInstallBottomSheet(activity, snapshot.file,
                        params, plugin, offered, scan, viewSource, review, (granted, enable) ->
                        install(activity, new Consent(snapshot, plugin, granted, scan), enable));
                sheet.setOnDismissListener(dialog -> {
                    if (!sheet.isInstalling()) snapshot.close();
                });
                sheet.show();
            });
        });
    }

    /**
     * Что показать галочками.
     *
     * Обычный плагин спрашивает по уликам разбора. У обфусцированного улик нет
     * по построению — имена переписаны, ни один маркер не совпадает, — и
     * короткий список читался бы как «плагин почти ничего не умеет». Поэтому
     * для него перечисляем всё: разбор не смог сказать ничего, решает человек.
     */
    private static Map<String, List<String>> offeredPermissions(
            Plugin plugin, Map<String, List<String>> capabilities) {
        final boolean obfuscated = PluginCapabilityScan.isObfuscated(capabilities);
        if (!capabilities.isEmpty() && !obfuscated) {
            Map<String, List<String>> offered = new LinkedHashMap<>(capabilities);
            List<String> extra = new ArrayList<>();
            if (plugin != null && plugin.permissionsDeclared) {
                extra.addAll(PluginPermissions.getRequested(plugin));
            }
            List<String> stored = plugin != null ? PluginPermissions.getStored(plugin.id) : null;
            if (stored != null) {
                extra.addAll(stored);
            }
            for (String permission : PluginPermissions.sanitize(extra)) {
                if (!PluginPermissions.UI.equals(permission) && !offered.containsKey(permission)) {
                    offered.put(permission, PluginCapabilityScan.evidenceOf(capabilities, permission));
                }
            }
            return offered;
        }
        List<String> fallback = new ArrayList<>(!obfuscated && plugin != null && plugin.permissionsDeclared
                ? PluginPermissions.getRequested(plugin)
                : PluginPermissions.REQUESTABLE);
        List<String> stored = plugin != null ? PluginPermissions.getStored(plugin.id) : null;
        if (stored != null) {
            fallback.addAll(stored);
            fallback.remove(PluginPermissions.UI);
        }
        Map<String, List<String>> offered = new LinkedHashMap<>();
        for (String permission : PluginPermissions.sanitize(fallback)) {
            offered.put(permission, PluginCapabilityScan.evidenceOf(capabilities, permission));
        }
        if (obfuscated) {
            offered.put(PluginCapabilityScan.KEY_OBFUSCATION,
                    PluginCapabilityScan.obfuscationEvidence(capabilities));
        }
        return offered;
    }

    /**
     * Лист установки: карточка плагина и галочки найденного.
     *
     * Разбор перечисляет не `__permissions__` (их объявляет меньшинство из 512
     * плагинов двух каталогов), а то, что нашлось в исходнике; каждая находка —
     * галочка, и у каждой раскрывашка с именами, по которым она нашлась.
     *
     * Галочки по умолчанию сняты. Плагин ставится ровно с тем, что отметили:
     * ничего не отметили — уровень «Изоляция», отметили что-то — «Ограниченный»,
     * отметили переписывание кода — «Доверенный».
     */
    record Consent(PluginInstallSnapshot snapshot, Plugin plugin, List<String> granted,
                   PluginCapabilityScan.ScanResult scan) {
        void apply() {
            grantOnConsent(plugin, granted);
            if (scan.completed()) PluginCapabilityScan.store(plugin.id, scan.capabilities());
            else PluginCapabilityScan.clear(plugin.id);
        }
    }

    /**
     * Зафиксировать выбор пользователя: отмеченные разрешения и уровень под них.
     *
     * Запись делается всегда, даже пустая: именно её наличие отличает плагин,
     * поставленный при модели разрешений, от старого, которому иначе достался
     * бы режим совместимости со всеми правами сразу.
     */
    private static void grantOnConsent(Plugin plugin, List<String> granted) {
        if (plugin == null || TextUtils.isEmpty(plugin.id)) {
            return;
        }
        PluginPermissions.setGranted(plugin.id, granted);
        final int level;
        if (granted.isEmpty()) {
            level = PluginTrustLevel.ISOLATED;
        } else if (granted.contains(PluginPermissions.HOOKS)
                || granted.contains(PluginPermissions.NATIVE)) {
            // Хуки живут только на доверенном уровне: там про это и сказано.
            level = PluginTrustLevel.TRUSTED;
        } else {
            level = PluginTrustLevel.GATED;
        }
        PluginTrustLevel.setLevel(plugin.id, level);
    }

    /**
     * @param enableAfterInstall галочка «включить после установки» из листа:
     *                           плагин без включения молчит, и без неё после
     *                           установки надо идти его искать и включать.
     */
    private static void install(Activity activity, Consent consent, boolean enableAfterInstall) {
        final String consentedId = consent.plugin().id;
        AlertDialog progress = new AlertDialog(activity, AlertDialog.ALERT_TYPE_SPINNER);
        progress.setMessage(LocaleController.getString(R.string.PluginsInstalling));
        progress.setCanCancel(false);
        progress.show();
        final boolean update = consentedId != null
                && PluginsController.getInstance().getPlugin(consentedId) != null;
        PluginsController.getInstance().installPlugin(consent.snapshot().file, enableAfterInstall, false,
                consent, (ok, error, plugin) -> {
                    consent.snapshot().close();
                    try {
                        progress.dismiss();
                    } catch (Throwable ignored) {
                    }
                    if (activity.isFinishing() || activity.isDestroyed()) return;
                    if (!ok) {
                        showError(activity, humanError(error, consentedId),
                                plugin == null ? null : plugin.loadDebug);
                        return;
                    }
                    showInstalled(plugin, update);
                });
    }

    /**
     * Ошибка установки человеческим языком.
     *
     * Плагин, которому не хватило разрешения, падал с текстом вида
     * «PermissionError: plugin 'quotecreate' is not allowed to modify files
     * (/storage/.../cache/quotecreate): missing the 'files' permission» — это
     * сообщение для разработчика, а не для того, кто ставит плагин. Разбираем
     * его обратно в понятное: чего не хватило и что с этим делать.
     *
     * Остальные ошибки оставляем как есть: там текст обычно и есть суть
     * (битый архив, нет метаданных), а прятать её было бы хуже.
     */
    private static boolean isPermissionDenial(CharSequence error) {
        if (error == null) {
            return false;
        }
        String text = error.toString();
        return text.contains("PermissionError") || text.contains("missing the");
    }

    private static CharSequence humanError(CharSequence error, String pluginId) {
        if (error == null) {
            return LocaleController.getString(R.string.PluginsInstallError);
        }
        if (!isPermissionDenial(error)) {
            return error;
        }
        String text = error.toString();
        String permission = null;
        for (String candidate : PluginPermissions.ALL) {
            if (text.contains("'" + candidate + "'")) {
                permission = candidate;
                break;
            }
        }
        if (permission == null) {
            return LocaleController.getString(R.string.PluginsInstallDeniedGeneric);
        }
        return LocaleController.formatString(R.string.PluginsInstallDenied,
                PluginPermissionsActivity.titleOf(permission));
    }

    /**
     * Итог установки — плашкой, а не диалогом: лист уже закрылся, и ещё одно
     * окно поверх списка человек закрывает не читая.
     */
    private static void showInstalled(Plugin plugin, boolean update) {
        org.telegram.ui.ActionBar.BaseFragment fragment =
                org.telegram.ui.LaunchActivity.getSafeLastFragment();
        CharSequence text = LocaleController.formatString(update ? R.string.PluginsUpdated : R.string.PluginsInstalled,
                plugin != null ? plugin.getDisplayName() : "");
        if (fragment == null || fragment.getParentActivity() == null) {
            return;
        }
        org.telegram.ui.Components.BulletinFactory.of(fragment)
                .createSimpleBulletin(R.raw.contact_check, text)
                .show();
    }

    private static void showError(Activity activity, CharSequence message) {
        showError(activity, message, null);
    }

    /**
     * Ошибка установки с кнопкой «копировать».
     *
     * Текст в диалоге короткий и для человека, а разбираться с плагином будет
     * его автор в другом чате — ему нужен traceback и версии. Поэтому полный
     * отчёт не показывается, а кладётся в буфер по кнопке.
     */
    private static void showError(Activity activity, CharSequence message, String debug) {
        if (activity == null || activity.isFinishing()) {
            return;
        }
        AlertDialog.Builder builder = new AlertDialog.Builder(activity)
                .setTitle(LocaleController.getString(R.string.PluginsInstallError))
                .setMessage(message)
                .setPositiveButton(LocaleController.getString(R.string.OK), null);
        final String report = debug != null && !debug.isEmpty()
                ? debug : (message == null ? null : message.toString());
        if (report != null && !report.isEmpty()) {
            builder.setNeutralButton(LocaleController.getString(R.string.PluginsInstallCopyReport),
                    (dialog, which) -> {
                        AndroidUtilities.addToClipboard(report);
                        if (!activity.isFinishing()) {
                            Toast.makeText(activity, LocaleController.getString(R.string.TextCopied),
                                    Toast.LENGTH_SHORT).show();
                        }
                    });
        }
        builder.show();
    }
}
