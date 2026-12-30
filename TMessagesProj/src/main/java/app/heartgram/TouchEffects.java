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

/** Cache immutable touch effects, never views or an Activity. */
@RequiresApi(26)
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
    private static Boolean amplitudeControl;

    static boolean hasAmplitudeControl() {
        if (amplitudeControl != null) return amplitudeControl;
        try {
            Vibrator motor = AndroidUtilities.getVibrator();
            if (motor != null) amplitudeControl = motor.hasAmplitudeControl();
        } catch (RuntimeException unavailable) {
            return false;
        }
        return Boolean.TRUE.equals(amplitudeControl);
    }

    private TouchEffects() {}

    private static boolean[] capabilities() {
        if (Build.VERSION.SDK_INT < 31) return NONE;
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

    /** Return false when unavailable. The caller decides whether a system fallback is safe. */
    @SuppressWarnings("deprecation")
    static boolean play(View view, Haptics.Kind kind, int profile, int power) {
        if (!view.isAttachedToWindow() || !view.isShown()) return false;
        try {
            // On older systems audio attributes alone do not guarantee this check.
            if (Build.VERSION.SDK_INT < 33 && Settings.System.getInt(view.getContext().getContentResolver(),
                    Settings.System.HAPTIC_FEEDBACK_ENABLED, 0) == 0) return false;
            boolean direct = profile >= Haptics.LIGHT_TICK;
            boolean primitives = Build.VERSION.SDK_INT >= 31 && available();
            if (power < 1 || power > Haptics.FAINT || (direct ? !primitives || !supports(profile) : profile < Haptics.SOFT || profile > Haptics.DISTINCT)) {
                return false;
            }
            final int key = (direct ? PROFILES + Haptics.FAINT * (profile - Haptics.LIGHT_TICK)
                    : Haptics.FAINT * (3 * kind.ordinal() + profile - 1)) + power - 1;
            VibrationEffect effect = CACHE[key];
            if (effect == null) {
                if (power == Haptics.FAINT) {
                    // A vendor click or long primitive can feel strong even at minimum scale.
                    boolean frequent = kind == Haptics.Kind.TICK;
                    if (hasAmplitudeControl()) {
                        effect = VibrationEffect.createOneShot(frequent ? 2 : 3, frequent ? 9 : 14);
                    } else if (Build.VERSION.SDK_INT >= 31 && supports(Haptics.LIGHT_TICK)) {
                        effect = VibrationEffect.startComposition()
                                .addPrimitive(TICK, frequent ? .005f : .012f).compose();
                    } else {
                        return false;
                    }
                } else if (Build.VERSION.SDK_INT >= 31 && primitives) {
                    effect = compose(kind, profile, power);
                } else {
                    effect = pulse(kind, profile, power, hasAmplitudeControl());
                }
                CACHE[key] = effect;
            }
            Vibrator motor = AndroidUtilities.getVibrator();
            if (Build.VERSION.SDK_INT >= 33) Api33.play(motor, effect);
            else motor.vibrate(effect, TOUCH_AUDIO);
            return true;
        } catch (RuntimeException unavailable) {
            return false;
        }
    }

    // Some OEMs expose a motor but none of the Android composition primitives.
    // Keep frequent ticks short and never queue a second hit while dragging.
    private static VibrationEffect pulse(Haptics.Kind kind, int profile, int power, boolean amplitude) {
        boolean tick = kind == Haptics.Kind.TICK;
        boolean pair = profile == Haptics.EXPRESSIVE && switch (kind) {
            case CONFIRM, HOLD, REJECT, TOGGLE, RELEASE -> true;
            default -> false;
        };
        int level = power;
        int duration = (profile == Haptics.SOFT ? 3 : profile == Haptics.DISTINCT ? 6 : 4)
                + level * (profile == Haptics.DISTINCT ? 4 : 2);
        if (tick) duration = Math.max(2, duration / 2);
        if (profile == Haptics.EXPRESSIVE) {
            duration += switch (kind) {
                case TOUCH -> -1;
                case HOLD, EDGE -> 3;
                case REJECT -> 5;
                default -> 0;
            };
        }
        int peak = level == 1 ? 76 : level == 2 ? 152 : 240;
        if (profile == Haptics.SOFT || tick) peak /= 2;
        if (!amplitude) peak = VibrationEffect.DEFAULT_AMPLITUDE;
        if (!pair) return VibrationEffect.createOneShot(duration, peak);
        int light = amplitude ? peak / 2 : peak;
        boolean falling = kind == Haptics.Kind.RELEASE;
        return VibrationEffect.createWaveform(
                new long[]{falling ? duration : 4, kind == Haptics.Kind.REJECT ? 44 : 27, falling ? 4 : duration},
                new int[]{falling ? peak : light, 0, falling ? light : peak}, -1);
    }

    @RequiresApi(31)
    private static VibrationEffect compose(Haptics.Kind kind, int profile, int power) {
        final float strength = power == 1 ? .39f : power == 3 ? 1f : .70f;
        VibrationEffect.Composition builder = VibrationEffect.startComposition();
        if (profile >= Haptics.LIGHT_TICK) {
            return builder.addPrimitive(PRIMITIVES[profile - Haptics.LIGHT_TICK], strength).compose();
        }
        // Never submit an unsupported primitive. Some devices report just one of click/tick.
        int tick = supports(Haptics.LIGHT_TICK) ? TICK : supports(Haptics.DEEP_TICK) ? LOW : CLICK;
        int click = supports(Haptics.CLICK) ? CLICK : tick;
        if (profile == Haptics.SOFT) {
            float scale = switch (kind) {
                case TICK -> .15f;
                case RELEASE, TOUCH -> .28f;
                case STEP, TOGGLE -> .42f;
                case EDGE, HOLD, REJECT -> .62f;
                case CONFIRM -> .50f;
            };
            return builder.addPrimitive(tick, scale * strength).compose();
        }
        if (profile == Haptics.DISTINCT) {
            return (kind == Haptics.Kind.TICK ? builder.addPrimitive(tick, strength * .60f)
                    : builder.addPrimitive(click, strength)).compose();
        }
        switch (kind) {
            case TICK -> builder.addPrimitive(tick, strength * .24f);
            case TOUCH -> builder.addPrimitive(tick, strength * .55f);
            case STEP -> builder.addPrimitive(supports(Haptics.DEEP_TICK) ? LOW : tick, strength * .83f);
            case EDGE -> {
                // Short stop and a much lighter rebound, without a long buzz during scrolling.
                int stop = supports(Haptics.THUD) ? THUD : click;
                builder.addPrimitive(stop, strength * .86f);
                if (power >= 2) builder.addPrimitive(tick, strength * .21f, 13);
            }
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
            case CONFIRM -> {
                // A rising accent for send/reaction, distinct from the falling edge and toggle.
                int lead = supports(Haptics.DEEP_TICK) ? LOW : tick;
                builder.addPrimitive(lead, strength * .38f).addPrimitive(click, strength, 18);
            }
            case REJECT -> builder.addPrimitive(click, strength * .9f).addPrimitive(click, strength * .65f, 54);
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
