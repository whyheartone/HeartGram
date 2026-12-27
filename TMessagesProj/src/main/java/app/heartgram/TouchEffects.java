package app.heartgram;

import android.media.AudioAttributes;
import android.os.Build;
import android.os.VibrationAttributes;
import android.os.VibrationEffect;
import android.os.Vibrator;
import android.provider.Settings;
import android.view.View;

import androidx.annotation.RequiresApi;

import org.telegram.messenger.AndroidUtilities;

/** API 31+ only. Cache immutable touch effects, never views or an Activity. */
@RequiresApi(31)
final class TouchEffects {
    private static final int TICK = VibrationEffect.Composition.PRIMITIVE_TICK;
    private static final int CLICK = VibrationEffect.Composition.PRIMITIVE_CLICK;
    private static final int LOW = VibrationEffect.Composition.PRIMITIVE_LOW_TICK;
    private static final int THUD = VibrationEffect.Composition.PRIMITIVE_THUD;
    private static final int RISE = VibrationEffect.Composition.PRIMITIVE_QUICK_RISE;
    private static final int FALL = VibrationEffect.Composition.PRIMITIVE_QUICK_FALL;
    private static final int[] PRIMITIVES = {
            TICK, LOW, CLICK, THUD, RISE, FALL, VibrationEffect.Composition.PRIMITIVE_SPIN
    };
    private static final AudioAttributes TOUCH_AUDIO = new AudioAttributes.Builder()
            .setUsage(AudioAttributes.USAGE_ASSISTANCE_SONIFICATION)
            .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION).build();
    private static final int PROFILES = Haptics.Kind.values().length * 3 * Haptics.FAINT;
    private static final VibrationEffect[] CACHE = new VibrationEffect[PROFILES + PRIMITIVES.length * Haptics.FAINT];
    private static final boolean[] NONE = new boolean[PRIMITIVES.length];
    private static volatile boolean[] supported;

    private TouchEffects() {}

    private static boolean[] capabilities() {
        boolean[] result = supported;
        if (result != null) return result;
        try {
            Vibrator motor = AndroidUtilities.getVibrator();
            if (motor != null && motor.hasVibrator()) result = motor.arePrimitivesSupported(PRIMITIVES);
        } catch (RuntimeException unavailable) {
            // OEM service implementations can reject capability queries.
        }
        if (result == null || result.length != PRIMITIVES.length) result = NONE;
        return supported = result;
    }

    static boolean supports(int pattern) {
        int i = pattern - Haptics.LIGHT_TICK;
        return i >= 0 && i < PRIMITIVES.length && capabilities()[i];
    }

    static boolean available() {
        return supports(Haptics.LIGHT_TICK) || supports(Haptics.DEEP_TICK) || supports(Haptics.CLICK);
    }

    /** Return false for the standard Android fallback. A system opt-out must remain silent. */
    @SuppressWarnings("deprecation")
    static boolean play(View view, Haptics.Kind kind, int profile, int power) {
        if (!view.isAttachedToWindow() || !view.isShown() || !available()) return false;
        try {
            // On older systems audio attributes alone do not guarantee this check.
            if (Build.VERSION.SDK_INT < 33 && Settings.System.getInt(view.getContext().getContentResolver(),
                    Settings.System.HAPTIC_FEEDBACK_ENABLED, 0) == 0) return false;
            boolean direct = profile >= Haptics.LIGHT_TICK;
            if (power < 1 || power > Haptics.FAINT || (direct ? !supports(profile) : profile < Haptics.SOFT || profile > Haptics.DISTINCT)) {
                return false;
            }
            final int key = (direct ? PROFILES + Haptics.FAINT * (profile - Haptics.LIGHT_TICK)
                    : Haptics.FAINT * (3 * kind.ordinal() + profile - 1)) + power - 1;
            VibrationEffect effect = CACHE[key];
            if (effect == null) CACHE[key] = effect = compose(kind, profile, power);
            Vibrator motor = AndroidUtilities.getVibrator();
            if (Build.VERSION.SDK_INT >= 33) Api33.play(motor, effect);
            else motor.vibrate(effect, TOUCH_AUDIO);
            return true;
        } catch (RuntimeException unavailable) {
            supported = NONE;
            return false;
        }
    }

    private static VibrationEffect compose(Haptics.Kind kind, int profile, int power) {
        final float strength = power == Haptics.FAINT ? .10f : power == 1 ? .39f : power == 3 ? 1f : .70f;
        VibrationEffect.Composition builder = VibrationEffect.startComposition();
        if (profile >= Haptics.LIGHT_TICK) {
            return builder.addPrimitive(PRIMITIVES[profile - Haptics.LIGHT_TICK], strength).compose();
        }
        // Never submit an unsupported primitive. Some devices report just one of click/tick.
        int tick = supports(Haptics.LIGHT_TICK) ? TICK : supports(Haptics.DEEP_TICK) ? LOW : CLICK;
        int click = supports(Haptics.CLICK) ? CLICK : tick;
        if (power == Haptics.FAINT) {
            // A single short texture, even for an expressive confirmation or long press.
            float scale = kind == Haptics.Kind.TICK ? .022f : profile == Haptics.SOFT ? .04f
                    : profile == Haptics.DISTINCT || kind == Haptics.Kind.EDGE ? .085f : .06f;
            return builder.addPrimitive(tick, scale).compose();
        }
        if (profile == Haptics.SOFT) {
            return builder.addPrimitive(tick, (kind == Haptics.Kind.TICK ? .15f : .42f) * strength).compose();
        }
        if (profile == Haptics.DISTINCT) {
            return (kind == Haptics.Kind.TICK ? builder.addPrimitive(tick, strength * .60f)
                    : builder.addPrimitive(click, strength)).compose();
        }
        switch (kind) {
            case TICK -> builder.addPrimitive(tick, strength * .24f);
            case TOUCH -> builder.addPrimitive(tick, strength * .55f);
            case STEP -> builder.addPrimitive(supports(Haptics.DEEP_TICK) ? LOW : tick, strength * .83f);
            case EDGE -> builder.addPrimitive(click, strength * .62f);
            case HOLD -> {
                if (supports(Haptics.THUD)) builder.addPrimitive(THUD, strength * .82f);
                else builder.addPrimitive(click, strength).addPrimitive(tick, strength * .42f, 19);
            }
            case TOGGLE -> {
                if (supports(Haptics.RISE)) builder.addPrimitive(RISE, strength * .62f);
                else builder.addPrimitive(tick, strength * .4f).addPrimitive(click, strength * .6f, 9);
            }
            case RELEASE -> {
                if (supports(Haptics.FALL)) builder.addPrimitive(FALL, strength * .46f);
                else builder.addPrimitive(click, strength * .44f).addPrimitive(tick, strength * .26f, 9);
            }
            case CONFIRM -> builder.addPrimitive(tick, strength * .5f).addPrimitive(click, strength * .88f, 16);
            case REJECT -> builder.addPrimitive(click, strength * .9f).addPrimitive(click, strength * .65f, 42);
        }
        return builder.compose();
    }

    @RequiresApi(33)
    private static final class Api33 {
        private static final VibrationAttributes TOUCH = VibrationAttributes.createForUsage(VibrationAttributes.USAGE_TOUCH);
        static void play(Vibrator motor, VibrationEffect effect) {
            motor.vibrate(effect, TOUCH);
        }
    }
}
