package app.exteraless.plugins;

import org.telegram.messenger.LocaleController;
import org.telegram.messenger.R;

import app.exteraless.plugins.ui.PluginPermissionsActivity;
import app.exteraless.plugins.xposed.XposedHooks;

/** Problems observed during this load only. Never keep exception texts, arguments or message data. */
public final class PluginStatus {
    private volatile String denied;
    private volatile boolean hookFailed;
    private volatile boolean callbackFailed;
    private volatile boolean menuFailed;

    void clear() {
        denied = null;
        hookFailed = callbackFailed = menuFailed = false;
    }

    private static PluginStatus status(String id) {
        Plugin plugin = id == null ? null : PluginsController.getInstance().getPlugin(id);
        return plugin == null ? null : plugin.status;
    }

    static void denied(String id, String permission) {
        PluginStatus status = status(id);
        if (status != null && PluginPermissions.isKnown(permission)) status.denied = permission;
    }

    static void hookFailed(String id) {
        PluginStatus status = status(id);
        if (status != null) status.hookFailed = true;
    }

    static void callbackFailed(String id) {
        PluginStatus status = status(id);
        if (status != null) status.callbackFailed = true;
    }

    public static void menuFailed(String id) {
        PluginStatus status = status(id);
        if (status != null) status.menuFailed = true;
    }

    public String warning(Plugin plugin) {
        if (!plugin.enabled || plugin.loadError != null) return null;
        if (!plugin.loaded) {
            return LocaleController.getString(PluginsController.getInstance().isSafeMode()
                    ? R.string.PluginsSafeModeSummary : R.string.HGPluginNotRunning);
        }
        String permission = denied;
        if (permission != null) {
            return LocaleController.formatString(R.string.HGPluginAccessIssue, PluginPermissionsActivity.titleOf(permission));
        }
        if (hookFailed) return LocaleController.getString(XposedHooks.isNativeHooksBroken()
                ? R.string.HGPluginHookEngine : R.string.HGPluginHookIssue);
        if (menuFailed) return LocaleController.getString(R.string.HGPluginMenuIssue);
        if (callbackFailed) return LocaleController.getString(R.string.HGPluginCallbackIssue);
        return null;
    }
}
