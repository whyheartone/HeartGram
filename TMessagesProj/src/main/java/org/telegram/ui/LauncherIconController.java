package org.telegram.ui;

import android.content.ComponentName;
import android.content.Context;
import android.content.pm.PackageManager;
import android.os.Build;

import androidx.annotation.RequiresApi;

import org.telegram.messenger.ApplicationLoader;
import org.telegram.messenger.FileLog;
import org.telegram.messenger.R;

import java.util.ArrayList;

public class LauncherIconController {
    // Older builds let users select these aliases. They still exist for installed shortcuts.
    private static final String[] RETIRED = {
            "BlueprintIcon", "RedIcon", "NyaIcon", "AyuIcon", "QuackIcon", "GoIcon", "HandIcon", "PlusIcon"
    };

    public static void tryFixLauncherIconIfNeeded() {
        for (LauncherIcon icon : LauncherIcon.values()) {
            if (isEnabled(icon)) {
                return;
            }
        }

        setIcon(LauncherIcon.EXTERALESS);
    }

    public static boolean isEnabled(LauncherIcon icon) {
        Context ctx = ApplicationLoader.applicationContext;
        ComponentName entry = icon.getComponentName(ctx);
        return isActive(ctx.getPackageManager().getComponentEnabledSetting(entry), entry, ctx);
    }

    private static boolean isActive(int state, ComponentName entry, Context ctx) {
        return state == PackageManager.COMPONENT_ENABLED_STATE_ENABLED
                || state == PackageManager.COMPONENT_ENABLED_STATE_DEFAULT
                && entry.equals(LauncherIcon.EXTERALESS.getComponentName(ctx));
    }

    public static void setIcon(LauncherIcon icon) {
        trySetIcon(icon);
    }

    /** Keep at least one valid launcher entry while switching. Leave unused aliases in their manifest state. */
    public static synchronized boolean trySetIcon(LauncherIcon icon) {
        if (icon == null) return false;
        Context ctx = ApplicationLoader.applicationContext;
        PackageManager pm = ctx.getPackageManager();
        try {
            ArrayList<ComponentName> previous = new ArrayList<>();
            for (LauncherIcon entry : LauncherIcon.values()) {
                if (entry != icon && isEnabled(entry)) previous.add(entry.getComponentName(ctx));
            }
            for (String key : RETIRED) {
                ComponentName entry = new ComponentName(ctx.getPackageName(), "org.telegram.messenger." + key);
                if (pm.getComponentEnabledSetting(entry) == PackageManager.COMPONENT_ENABLED_STATE_ENABLED) {
                    previous.add(entry);
                }
            }
            ComponentName target = icon.getComponentName(ctx);
            int state = pm.getComponentEnabledSetting(target);
            boolean enable = !isActive(state, target, ctx);
            if (!enable && previous.isEmpty()) return true;
            if (Build.VERSION.SDK_INT >= 33) {
                try {
                    switchTogether(pm, target, enable, previous);
                    return true;
                } catch (UnsupportedOperationException unsupported) {
                    // Some vendor package managers only expose the older operation.
                }
            }
            if (enable) {
                pm.setComponentEnabledSetting(target, PackageManager.COMPONENT_ENABLED_STATE_ENABLED, PackageManager.DONT_KILL_APP);
            }
            for (ComponentName entry : previous) {
                try {
                    pm.setComponentEnabledSetting(entry, PackageManager.COMPONENT_ENABLED_STATE_DISABLED, PackageManager.DONT_KILL_APP);
                } catch (RuntimeException error) {
                    // A vendor service can throw after committing a write. Never undo the only launcher.
                    if (enable && isActive(pm.getComponentEnabledSetting(entry), entry, ctx)) {
                        pm.setComponentEnabledSetting(target, state, PackageManager.DONT_KILL_APP);
                    }
                    throw error;
                }
            }
            return true;
        } catch (RuntimeException error) {
            FileLog.e(error);
            return false;
        }
    }

    @RequiresApi(33)
    private static void switchTogether(PackageManager pm, ComponentName target, boolean enable,
                                       ArrayList<ComponentName> previous) {
        ArrayList<PackageManager.ComponentEnabledSetting> changes = new ArrayList<>();
        if (enable) {
            changes.add(new PackageManager.ComponentEnabledSetting(target,
                    PackageManager.COMPONENT_ENABLED_STATE_ENABLED, PackageManager.DONT_KILL_APP));
        }
        for (ComponentName entry : previous) {
            changes.add(new PackageManager.ComponentEnabledSetting(entry,
                    PackageManager.COMPONENT_ENABLED_STATE_DISABLED, PackageManager.DONT_KILL_APP));
        }
        pm.setComponentEnabledSettings(changes);
    }

    public enum LauncherIcon {
        EXTERALESS("ExteralessIcon", R.drawable.exteraless_icon_art,
                R.drawable.exteraless_icon_foreground, R.string.AppIconExteraless),
        MONO("MonoIcon", R.drawable.mono_icon_background,
                R.drawable.app_icon_empty_foreground, R.string.AppIconMono),
        NOTHING("NothingIcon", R.drawable.nothing_icon_background,
                R.drawable.app_icon_empty_foreground, R.string.AppIconNothing),
        HG_RUBY("HgRubyIcon", R.drawable.hg_icon_ruby_bg,
                R.drawable.hg_icon_ruby_fg, R.string.HGIconRuby),
        HG_LETTER("HgLetterIcon", R.drawable.hg_icon_letter_bg,
                R.drawable.hg_icon_letter_fg, R.string.HGIconLetter),
        HG_ORBIT("HgOrbitIcon", R.drawable.hg_icon_orbit_bg,
                R.drawable.hg_icon_orbit_fg, R.string.HGIconOrbit),
        HG_MIDNIGHT("HgMidnightIcon", R.drawable.hg_icon_midnight_bg,
                R.drawable.hg_icon_midnight_fg, R.string.HGIconMidnight),
        HG_SNOW("HgSnowIcon", R.drawable.hg_icon_snow_bg,
                R.drawable.hg_icon_snow_fg, R.string.HGIconSnow),
        HG_LAVENDER("HgLavenderIcon", R.drawable.hg_icon_lavender_bg,
                R.drawable.hg_icon_lavender_fg, R.string.HGIconLavender),
        HG_OCEAN("HgOceanIcon", R.drawable.hg_icon_ocean_bg,
                R.drawable.hg_icon_ocean_fg, R.string.HGIconOcean),
        HG_MINT("HgMintIcon", R.drawable.hg_icon_mint_bg,
                R.drawable.hg_icon_mint_fg, R.string.HGIconMint),
        HG_SUNSET("HgSunsetIcon", R.drawable.hg_icon_sunset_bg,
                R.drawable.hg_icon_sunset_fg, R.string.HGIconSunset),
        HG_MONET("HgMonetIcon", R.drawable.hg_icon_monet_bg,
                R.drawable.hg_icon_monet_fg, R.string.HGIconMonet),
        TELEGRAM("TelegramIcon", R.drawable.icon_background_sa, R.mipmap.icon_foreground_sa, R.string.AppIconTelegramOriginal),
        VINTAGE("VintageIcon", R.drawable.icon_6_background_sa, R.mipmap.icon_6_foreground_sa, R.string.AppIconVintage),
        AQUA("AquaIcon", R.drawable.icon_4_background_sa, R.mipmap.icon_foreground_sa, R.string.AppIconAqua),
        PREMIUM("PremiumIcon", R.drawable.icon_3_background_sa, R.mipmap.icon_3_foreground_sa, R.string.AppIconPremium),
        TURBO("TurboIcon", R.drawable.icon_5_background_sa, R.mipmap.icon_5_foreground_sa, R.string.AppIconTurbo),
        NOX("NoxIcon", R.mipmap.icon_2_background_sa, R.mipmap.icon_foreground_sa, R.string.AppIconNox);

        public final String key;
        public final int background;
        public final int foreground;
        public final int title;
        public final boolean premium;

        private ComponentName componentName;

        public ComponentName getComponentName(Context ctx) {
            if (componentName == null) {
                componentName = new ComponentName(ctx.getPackageName(), "org.telegram.messenger." + key);
            }
            return componentName;
        }

        LauncherIcon(String key, int background, int foreground, int title) {
            this(key, background, foreground, title, false);
        }

        LauncherIcon(String key, int background, int foreground, int title, boolean premium) {
            this.key = key;
            this.background = background;
            this.foreground = foreground;
            this.title = title;
            this.premium = premium;
        }

    }
}
