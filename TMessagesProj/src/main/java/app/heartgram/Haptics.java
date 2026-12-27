package app.heartgram;

import android.content.SharedPreferences;
import android.os.Build;
import android.os.SystemClock;
import android.view.HapticFeedbackConstants;
import android.view.View;

import tw.nekomimi.nekogram.NekoConfig;

/** Semantic, opt-in touch feedback. Let Android choose the waveform for the hardware. */
public final class Haptics {
    public static final String ENABLED = "haptic_enabled";
    private static final String PROFILE = "haptic_profile";
    private static final String POWER = "haptic_power";
    private static final String DENSITY = "haptic_density";
    public static final int FOLLOW = 0, SOFT = 1, EXPRESSIVE = 2, DISTINCT = 3, OFF = 4;

    public enum Group {
        NAVIGATION("haptic_group_navigation"),
        CHAT("haptic_group_chat"),
        MEDIA("haptic_group_media"),
        PLAYER("haptic_group_player"),
        CONTROLS("haptic_group_controls");

        public final String key;
        Group(String key) { this.key = key; }
    }

    enum Kind { TOUCH, STEP, EDGE, HOLD, TOGGLE, CONFIRM, TICK, REJECT, RELEASE }

    public enum Action {
        TAB(Group.NAVIGATION, Kind.STEP, "haptic_tab"),
        FOLDER(Group.NAVIGATION, Kind.STEP, "haptic_folder"),
        OPEN(Group.NAVIGATION, Kind.TOUCH, "haptic_open"),
        BACK(Group.NAVIGATION, Kind.EDGE, "haptic_back"),
        LIST(Group.NAVIGATION, Kind.TOUCH, "haptic_list"),
        CONTEXT(Group.NAVIGATION, Kind.HOLD, "haptic_context"),
        MENU_ITEM(Group.NAVIGATION, Kind.TOUCH, "haptic_menu_item"),
        MENU(Group.CHAT, Kind.HOLD, "haptic_menu"),
        REACTION(Group.CHAT, Kind.CONFIRM, "haptic_reaction"),
        REPLY(Group.CHAT, Kind.EDGE, "haptic_reply"),
        SELECT(Group.CHAT, Kind.TOGGLE, "haptic_select"),
        SEND(Group.CHAT, Kind.CONFIRM, "haptic_send"),
        RECORD(Group.CHAT, Kind.HOLD, "haptic_record"),
        EMOJI(Group.CHAT, Kind.STEP, "haptic_emoji"),
        TEXT(Group.CHAT, Kind.TICK, "haptic_text"),
        GALLERY(Group.MEDIA, Kind.TOGGLE, "haptic_gallery"),
        VIEWER(Group.MEDIA, Kind.STEP, "haptic_viewer"),
        CAMERA(Group.MEDIA, Kind.STEP, "haptic_camera"),
        EDITOR(Group.MEDIA, Kind.TICK, "haptic_editor"),
        STORY(Group.MEDIA, Kind.STEP, "haptic_story"),
        CALL(Group.MEDIA, Kind.TOGGLE, "haptic_call"),
        PLAY(Group.PLAYER, Kind.CONFIRM, "haptic_play"),
        SKIP(Group.PLAYER, Kind.STEP, "haptic_skip"),
        SEEK(Group.PLAYER, Kind.TICK, "haptic_seek"),
        OPTIONS(Group.PLAYER, Kind.TOGGLE, "haptic_options"),
        SWITCH(Group.CONTROLS, Kind.TOGGLE, "haptic_switch"),
        SLIDER(Group.CONTROLS, Kind.TICK, "haptic_slider"),
        PICKER(Group.CONTROLS, Kind.TICK, "haptic_picker"),
        DRAG(Group.CONTROLS, Kind.EDGE, "haptic_drag"),
        DIALOG(Group.CONTROLS, Kind.CONFIRM, "haptic_dialog"),
        KEY(Group.CONTROLS, Kind.TOUCH, "haptic_key"),
        ERROR(Group.CONTROLS, Kind.REJECT, "haptic_error"),
        WEB(Group.CONTROLS, Kind.STEP, "haptic_web"),
        EFFECT(Group.CONTROLS, Kind.STEP, "haptic_effect");

        public final Group group;
        public final String key;
        final Kind kind;

        Action(Group group, Kind kind, String key) {
            this.group = group;
            this.kind = kind;
            this.key = key;
        }
    }

    private Haptics() {}

    public static boolean enabled() {
        return HeartGramPrefs.prefs().getBoolean(ENABLED, false);
    }

    public static void setEnabled(boolean enabled) {
        HeartGramPrefs.prefs().edit().putBoolean(ENABLED, enabled).apply();
    }

    public static boolean groupEnabled(Group group) {
        return HeartGramPrefs.prefs().getBoolean(group.key, true);
    }

    public static void setGroupEnabled(Group group, boolean enabled) {
        HeartGramPrefs.prefs().edit().putBoolean(group.key, enabled).apply();
    }

    // Zero lets Android generate every effect, even on hardware that supports compositions.
    public static boolean canScale() {
        return Build.VERSION.SDK_INT >= 31 && TouchEffects.available();
    }

    public static int power() {
        int value = HeartGramPrefs.prefs().getInt(POWER, 2);
        return value >= 0 && value <= 3 ? value : 2;
    }

    public static void setPower(int power) {
        if (power >= 0 && power <= 3) HeartGramPrefs.prefs().edit().putInt(POWER, power).apply();
    }

    public static int density() {
        int value = HeartGramPrefs.prefs().getInt(DENSITY, 2);
        return value >= 1 && value <= 3 ? value : 2;
    }

    public static void setDensity(int value) {
        if (value >= 1 && value <= 3) HeartGramPrefs.prefs().edit().putInt(DENSITY, value).apply();
    }

    public static int profile() {
        int value = HeartGramPrefs.prefs().getInt(PROFILE, EXPRESSIVE);
        return value >= SOFT && value <= DISTINCT ? value : EXPRESSIVE;
    }

    public static int choice(Action action) {
        int value = HeartGramPrefs.prefs().getInt(action.key, FOLLOW);
        return value >= FOLLOW && value <= OFF ? value : FOLLOW;
    }

    public static void select(Action action, int value) {
        SharedPreferences.Editor editor = HeartGramPrefs.prefs().edit();
        if (action == null) {
            if (value < SOFT || value > DISTINCT) return;
            editor.putInt(PROFILE, value);
        } else if (value == FOLLOW) {
            editor.remove(action.key);
        } else {
            if (value < SOFT || value > OFF) return;
            editor.putInt(action.key, value);
        }
        editor.apply();
    }

    public static void resetStyles() {
        SharedPreferences.Editor editor = HeartGramPrefs.prefs().edit().remove(PROFILE).remove(POWER).remove(DENSITY);
        for (Group group : Group.values()) editor.remove(group.key);
        for (Action action : Action.values()) editor.remove(action.key);
        editor.apply();
    }

    private static int style(Action action) {
        if (!groupEnabled(action.group)) return OFF;
        int value = choice(action);
        return value == FOLLOW ? profile() : value;
    }

    public static void tap(View view, Action action) {
        change(view, action, true);
    }

    public static void toggle(View view, boolean on) {
        change(view, Action.SWITCH, on);
    }

    public static void change(View view, Action action, boolean on) {
        if (enabled()) emit(view, action.kind, style(action), on, false);
    }

    public static void sample(View view, Action action) {
        if (!enabled()) return;
        // An explicit preview is distinct from selecting a menu item moments earlier.
        emit(view, action == null ? Kind.CONFIRM : action.kind, action == null ? profile() : style(action), true, true);
    }

    /** Existing actions retain their normal feedback until the custom profile is enabled. */
    public static boolean replace(View view, Action action, int original) {
        return replace(view, action, original, 0);
    }

    public static boolean replace(View view, Action action, int original, int flags) {
        if (view == null || NekoConfig.disableVibration.Bool() || original < 0) return false;
        if (!enabled()) {
            return flags == 0 ? view.performHapticFeedback(original) : view.performHapticFeedback(original, flags);
        }
        return emit(view, action.kind, style(action), true, false);
    }

    /** Replaces raw 200 ms form-error vibrations, including when Android feedback is disabled. */
    public static void reject(View view) {
        replace(view, Action.ERROR, Build.VERSION.SDK_INT >= 30
                ? HapticFeedbackConstants.REJECT : HapticFeedbackConstants.LONG_PRESS);
    }

    public static void cursor(View view, Action action) {
        if (enabled()) tap(view, action);
        else org.telegram.messenger.AndroidUtilities.vibrateCursor(view);
    }

    private static long lastPulse = -100;

    private static boolean emit(View view, Kind kind, int profile, boolean on, boolean sample) {
        if (profile == OFF || view == null || NekoConfig.disableVibration.Bool()
                || !view.isHapticFeedbackEnabled()) return false;
        long now = SystemClock.uptimeMillis();
        // Nested click and gesture callbacks for a single physical press can land in the same frame.
        if (!sample && now >= lastPulse && now - lastPulse < 28) return false;
        if (!on && kind == Kind.TOGGLE) kind = Kind.RELEASE;
        int power = power();
        boolean performed = power != 0 && Build.VERSION.SDK_INT >= 31
                && TouchEffects.play(view, kind, profile, power);
        if (!performed) performed = view.performHapticFeedback(systemEffect(kind, profile));
        if (performed) lastPulse = now;
        return performed;
    }

    private static int systemEffect(Kind kind, int profile) {
        boolean modern = Build.VERSION.SDK_INT >= 34;
        int light = Build.VERSION.SDK_INT >= 27
                ? HapticFeedbackConstants.TEXT_HANDLE_MOVE : HapticFeedbackConstants.CLOCK_TICK;
        int click = Build.VERSION.SDK_INT >= 23
                ? HapticFeedbackConstants.CONTEXT_CLICK : HapticFeedbackConstants.KEYBOARD_TAP;
        if (kind == Kind.TICK) {
            if (modern) return profile == DISTINCT ? HapticFeedbackConstants.SEGMENT_TICK
                    : HapticFeedbackConstants.SEGMENT_FREQUENT_TICK;
            return profile == DISTINCT ? HapticFeedbackConstants.CLOCK_TICK : light;
        }
        if (profile == SOFT) return modern ? HapticFeedbackConstants.SEGMENT_TICK : light;
        if (kind == Kind.REJECT && Build.VERSION.SDK_INT >= 30) return HapticFeedbackConstants.REJECT;
        if (profile == DISTINCT) return switch (kind) {
            case STEP, TOUCH, TOGGLE, RELEASE -> click;
            default -> HapticFeedbackConstants.LONG_PRESS;
        };
        return switch (kind) {
            case TOGGLE -> modern ? HapticFeedbackConstants.TOGGLE_ON : HapticFeedbackConstants.KEYBOARD_TAP;
            case RELEASE -> modern ? HapticFeedbackConstants.TOGGLE_OFF : light;
            case EDGE -> modern ? HapticFeedbackConstants.GESTURE_THRESHOLD_ACTIVATE : click;
            case HOLD, REJECT -> HapticFeedbackConstants.LONG_PRESS;
            case CONFIRM -> Build.VERSION.SDK_INT >= 30 ? HapticFeedbackConstants.CONFIRM : click;
            case TOUCH -> HapticFeedbackConstants.KEYBOARD_TAP;
            default -> modern ? HapticFeedbackConstants.SEGMENT_TICK : HapticFeedbackConstants.CLOCK_TICK;
        };
    }

    /** Owned by the touched view, never fed from playback or a programmatic setProgress. */
    public static final class Drag {
        private final Action action;
        private int profile, steps, last, frequency;
        private long lastTime;
        private boolean ticked;

        public Drag(Action action) { this.action = action; }

        public void start(float progress, int intervals) {
            profile = enabled() ? style(action) : OFF;
            if (profile == OFF) return;
            frequency = density();
            int limit = frequency == 1 ? 16 : frequency == 3 ? 48 : 32;
            steps = intervals <= 0 ? limit : Math.min(intervals, limit);
            last = position(progress);
            ticked = false;
        }

        private int position(float progress) {
            if (progress <= 0) return 0;
            if (progress >= 1) return steps;
            return Math.round(steps * progress);
        }

        public void move(View view, float progress) {
            if (profile == OFF || steps == 0) return;
            int next = position(progress);
            if (next == last) return;
            last = next;
            long now = SystemClock.uptimeMillis();
            boolean edge = next == 0 || next == steps;
            long interval = edge ? 30 : frequency == 1 ? 85 : frequency == 3 ? 42 : 55;
            if (ticked && now - lastTime < interval) return;
            emit(view, edge ? Kind.EDGE : Kind.TICK, profile, true, false);
            ticked = true;
            lastTime = now;
        }

        public void end(View view, float progress) {
            if (profile != OFF && steps != 0) {
                if (!ticked) emit(view, Kind.EDGE, profile, true, false);
                else move(view, progress);
            }
            cancel();
        }

        public void cancel() {
            steps = 0;
        }
    }
}
