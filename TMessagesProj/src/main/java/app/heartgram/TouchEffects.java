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
    private static final AudioAttributes TOUCH_AUDIO = new AudioAttributes.Builder()
            .setUsage(AudioAttributes.USAGE_ASSISTANCE_SONIFICATION)
            .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION).build();
    private static final VibrationEffect[] CACHE = new VibrationEffect[Haptics.Kind.values().length * 9];
    private static Boolean supported;

    private TouchEffects() {}

    static boolean available() {
        if (supported == null) {
            try {
                Vibrator motor = AndroidUtilities.getVibrator();
                supported = motor != null && motor.hasVibrator() && motor.areAllPrimitivesSupported(TICK, CLICK);
            } catch (RuntimeException unavailable) {
                supported = false;
            }
        }
        return supported;
    }

    /** Return false for the standard Android fallback. A system opt-out must remain silent. */
    @SuppressWarnings("deprecation")
    static boolean play(View view, Haptics.Kind kind, int profile, int power) {
        if (!view.isAttachedToWindow() || !view.isShown() || !available()) return false;
        try {
            // On older systems audio attributes alone do not guarantee this check.
            if (Build.VERSION.SDK_INT < 33 && Settings.System.getInt(view.getContext().getContentResolver(),
                    Settings.System.HAPTIC_FEEDBACK_ENABLED, 0) == 0) return false;
            final int key = 9 * kind.ordinal() + 3 * (profile - 1) + power - 1;
            VibrationEffect effect = CACHE[key];
            if (effect == null) CACHE[key] = effect = compose(kind, profile, power);
            Vibrator motor = AndroidUtilities.getVibrator();
            if (Build.VERSION.SDK_INT >= 33) Api33.play(motor, effect);
            else motor.vibrate(effect, TOUCH_AUDIO);
            return true;
        } catch (RuntimeException unavailable) {
            supported = false;
            return false;
        }
    }

    private static VibrationEffect compose(Haptics.Kind kind, int profile, int power) {
        final float strength = power == 1 ? 0.39f : power == 3 ? 1f : .70f;
        VibrationEffect.Composition builder = VibrationEffect.startComposition();
        if (profile == Haptics.SOFT) {
            return builder.addPrimitive(TICK, (kind == Haptics.Kind.TICK ? .15f : .42f) * strength).compose();
        }
        if (profile == Haptics.DISTINCT) {
            return (kind == Haptics.Kind.TICK ? builder.addPrimitive(TICK, strength * .60f)
                    : builder.addPrimitive(CLICK, strength)).compose();
        }
        // Short, asymmetric pairs distinguish a completed gesture from an ordinary tap.
        switch (kind) {
            case TICK -> builder.addPrimitive(TICK, strength * .24f);
            case TOUCH -> builder.addPrimitive(TICK, strength * .55f);
            case STEP -> builder.addPrimitive(TICK, strength * .83f);
            case EDGE -> builder.addPrimitive(CLICK, strength * .62f);
            case HOLD -> builder.addPrimitive(CLICK, strength).addPrimitive(TICK, strength * .42f, 19);
            case TOGGLE -> builder.addPrimitive(TICK, strength * .4f).addPrimitive(CLICK, strength * .6f, 9);
            case RELEASE -> builder.addPrimitive(CLICK, strength * .44f).addPrimitive(TICK, strength * .26f, 9);
            case CONFIRM -> builder.addPrimitive(TICK, strength * .5f).addPrimitive(CLICK, strength * .88f, 16);
            case REJECT -> builder.addPrimitive(CLICK, strength * .9f).addPrimitive(CLICK, strength * .65f, 42);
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
