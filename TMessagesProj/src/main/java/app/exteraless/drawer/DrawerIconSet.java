package app.exteraless.drawer;

import app.exteraless.appearance.AppearanceConfig;
import org.telegram.messenger.R;
import org.telegram.ui.ActionBar.Theme;

/** Presentation only: action IDs, visibility and ordering belong to MainMenuLayout. */
public final class DrawerIconSet {
    public static final int COUNT = 6;
    private static final int AUTO = 0, DEFAULT = 1, NEW_YEAR = 2, VALENTINE = 3, HALLOWEEN = 4, FILLED = 5;
    private DrawerIconSet() {}

    public static int current() {
        int value = AppearanceConfig.drawerIconSet.Int();
        return value >= AUTO && value < COUNT ? value : DEFAULT;
    }

    public static int season() {
        int selected = current();
        if (selected != AUTO) return selected;
        return switch (Theme.getEventType()) {
            case 0 -> NEW_YEAR;
            case 1 -> VALENTINE;
            case 2 -> HALLOWEEN;
            default -> DEFAULT;
        };
    }

    public static int label(int choice) {
        return switch (choice) {
            case FILLED -> R.string.HGDrawerIconsFilled;
            case AUTO -> R.string.HGDrawerIconsAuto;
            case NEW_YEAR -> R.string.HGDrawerIconsWinter;
            case VALENTINE -> R.string.HGDrawerIconsValentine;
            case HALLOWEEN -> R.string.HGDrawerIconsHalloween;
            default -> R.string.HGDrawerIconsDefault;
        };
    }

    public static int menuIcon(int choice) {
        return switch (choice) {
            case FILLED -> R.drawable.baseline_bookmark_24;
            case AUTO -> R.drawable.msg_calendar;
            case NEW_YEAR -> R.drawable.hg_nav_snow;
            case VALENTINE -> R.drawable.hg_nav_heart;
            case HALLOWEEN -> R.drawable.ayu_ghost;
            default -> R.drawable.msg_block;
        };
    }

    public static int icon(int id, int original) { return icon(season(), id, original); }

    static int icon(int season, int id, int original) {
        if (season < NEW_YEAR || season >= COUNT) return original;
        MainMenuItem item = MainMenuItem.getById(id);
        if (item == null) return original;
        if (season == FILLED) {
            return switch (item) {
                case PROFILE -> R.drawable.baseline_person_24;
                case ARCHIVE -> R.drawable.baseline_archive_24;
                case CONTACTS -> R.drawable.baseline_group_24;
                case NEW_GROUP -> R.drawable.baseline_group_add_24;
                case NEW_CHANNEL -> R.drawable.msg_channel_filled;
                case CALLS -> R.drawable.baseline_call_24;
                case SAVED -> R.drawable.baseline_bookmark_24;
                case SETTINGS -> R.drawable.baseline_settings_24;
                case BROWSER -> R.drawable.baseline_public_24;
                case PLUGINS -> R.drawable.baseline_extension_24;
                case QR -> R.drawable.header_qr_24;
                case RECENT_CHATS -> R.drawable.baseline_access_time_filled_24;
                case WALLET -> R.drawable.baseline_account_balance_wallet_24;
                case EXTERALESS_SETTINGS -> R.drawable.baseline_favorite_20;
                case KILL_APP -> R.drawable.baseline_exit_to_app_24;
                case FEED, TELEGRAM_NEWS -> R.drawable.baseline_chat_bubble_24;
                default -> original;
            };
        }
        return switch (item) {
            case PROFILE -> season == NEW_YEAR ? R.drawable.hg_drawer_profile_ny
                    : season == VALENTINE ? R.drawable.hg_drawer_profile_14 : R.drawable.hg_drawer_profile_hw;
            case ARCHIVE -> season == NEW_YEAR ? R.drawable.hg_drawer_archive_ny
                    : season == VALENTINE ? R.drawable.hg_drawer_archive_14 : R.drawable.hg_drawer_archive_hw;
            case QR -> season == NEW_YEAR ? R.drawable.hg_drawer_qr_ny
                    : season == VALENTINE ? R.drawable.hg_drawer_qr_14 : R.drawable.hg_drawer_qr_hw;
            case CALLS -> season == NEW_YEAR ? R.drawable.msg_calls_ny_solar
                    : season == VALENTINE ? R.drawable.msg_calls_14_solar : R.drawable.msg_calls_hw_solar;
            case NEW_CHANNEL -> season == NEW_YEAR ? R.drawable.msg_channel_ny_solar
                    : season == VALENTINE ? R.drawable.msg_channel_14_solar : R.drawable.msg_channel_hw_solar;
            case CONTACTS -> season == NEW_YEAR ? R.drawable.msg_contacts_ny_solar
                    : season == VALENTINE ? R.drawable.msg_contacts_14_solar : R.drawable.msg_contacts_hw_solar;
            case NEW_GROUP -> season == NEW_YEAR ? R.drawable.msg_groups_ny_solar
                    : season == VALENTINE ? R.drawable.msg_groups_14_solar : R.drawable.msg_groups_hw_solar;
            case SAVED -> season == NEW_YEAR ? R.drawable.msg_saved_ny_solar
                    : season == VALENTINE ? R.drawable.msg_saved_14_solar : R.drawable.msg_saved_hw_solar;
            case SETTINGS -> season == NEW_YEAR ? R.drawable.msg_settings_ny_solar
                    : season == VALENTINE ? R.drawable.msg_settings_14_solar : R.drawable.msg_settings_hw_solar;
            default -> original;
        };
    }
}
