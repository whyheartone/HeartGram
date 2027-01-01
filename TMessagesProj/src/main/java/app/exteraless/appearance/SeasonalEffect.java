package app.exteraless.appearance;

import android.os.SystemClock;
import java.util.Calendar;

import org.telegram.messenger.LiteMode;
import org.telegram.ui.ActionBar.Theme;

import static app.heartgram.HeartGramLabels.tr;

public enum SeasonalEffect {
    HOLIDAYS, SNOW, FIREWORKS, OFF, SAKURA, LEAVES, FIREFLIES, AUTO, RAIN, GLASS;

    // Preserve the indices of both original Telegram pickers, including their different Off values.
    private static final SeasonalEffect[] HEADER = {HOLIDAYS, SNOW, FIREWORKS, OFF, SAKURA, LEAVES, FIREFLIES, AUTO, RAIN, GLASS};
    private static final SeasonalEffect[] BACKGROUND = {HOLIDAYS, SNOW, OFF, SAKURA, LEAVES, FIREFLIES, AUTO, RAIN, GLASS};

    public static SeasonalEffect choice(boolean header, int value) {
        SeasonalEffect[] choices = header ? HEADER : BACKGROUND;
        return value >= 0 && value < choices.length ? choices[value] : OFF;
    }

    int index(boolean header) {
        SeasonalEffect[] choices = header ? HEADER : BACKGROUND;
        for (int i = 0; i < choices.length; i++) {
            if (choices[i] == this) return i;
        }
        return -1;
    }

    public static String[] labels(boolean header) {
        SeasonalEffect[] choices = header ? HEADER : BACKGROUND;
        String[] result = new String[choices.length];
        for (int i = 0; i < choices.length; i++) result[i] = choices[i].label();
        return result;
    }

    public static String title(String key) {
        return switch (key) {
            case "headerEffect" -> tr("Шапка", "Top bar");
            case "drawerEffect" -> tr("Боковое меню", "Side menu");
            case "wallpaperEffect" -> tr("Фон чатов", "Chat wallpaper");
            default -> tr("Сезонные эффекты", "Seasonal effects");
        };
    }

    public String label() {
        return switch (this) {
            case HOLIDAYS -> tr("По праздникам", "Holidays");
            case SNOW -> tr("Снег", "Snow");
            case FIREWORKS -> tr("Фейерверки", "Fireworks");
            case OFF -> tr("Выкл.", "Off");
            case SAKURA -> tr("Сакура", "Cherry blossoms");
            case LEAVES -> tr("Листопад", "Autumn leaves");
            case FIREFLIES -> tr("Светлячки", "Fireflies");
            case AUTO -> tr("Авто по сезону", "By season");
            case RAIN -> tr("Дождь", "Rain");
            case GLASS -> tr("Капли на стекле", "Raindrops on glass");
        };
    }

    static SeasonalEffect forMonth(int month) {
        if (month < Calendar.MARCH || month == Calendar.DECEMBER) return SNOW;
        if (month < Calendar.JUNE) return SAKURA;
        if (month < Calendar.SEPTEMBER) return FIREFLIES;
        return LEAVES;
    }

    // Shared by the visible views on the UI thread. No clock listener or background timer.
    private static long refreshAt;
    private static SeasonalEffect season;

    public SeasonalEffect backgroundEffect() {
        if (this != HOLIDAYS) return resolve();
        return LiteMode.isEnabled(LiteMode.FLAG_CHAT_BACKGROUND)
                && Theme.canStartHolidayAnimation() ? SNOW : OFF;
    }

    public SeasonalEffect resolve() {
        if (this != AUTO) return this;
        long now = SystemClock.elapsedRealtime();
        if (now >= refreshAt) {
            season = forMonth(Calendar.getInstance().get(Calendar.MONTH));
            refreshAt = now + 60_000L;
        }
        return season;
    }
}
