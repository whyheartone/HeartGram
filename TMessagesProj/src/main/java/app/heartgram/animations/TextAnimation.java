package app.heartgram.animations;

import android.animation.Animator;
import android.animation.AnimatorListenerAdapter;
import android.animation.ValueAnimator;
import android.graphics.BlurMaskFilter;
import android.graphics.Color;
import android.os.Build;
import android.text.Editable;
import android.text.InputType;
import android.text.Layout;
import android.text.NoCopySpan;
import android.text.Spannable;
import android.text.TextPaint;
import android.text.TextWatcher;
import android.text.style.CharacterStyle;
import android.text.style.UpdateAppearance;
import android.view.View;
import android.view.inputmethod.BaseInputConnection;
import android.widget.EditText;

import java.util.ArrayList;

import app.heartgram.HeartGramPrefs;


/**
 * Анимация набираемого текста в поле ввода: каждая новая буква
 * появляется плавно, с выбранным характером и по желанию из размытия.
 * Буква анимируется своим span (только отрисовка, без перестройки текста),
 * после анимации span снимается, в отправку ничего не попадает.
 */
public final class TextAnimation {
    public static final String[] PRESETS = {"Спокойный", "Сбалансированный", "Максимальный"};
    public static final String[] CHARACTERS = {"Плавно", "Снизу", "Сверху", "С перелётом"};
    public static final String[] DURATIONS = {"160 мс", "260 мс", "380 мс", "520 мс"};
    private static final int[] DURATION_MS = {160, 260, 380, 520};

    private TextAnimation() {
    }

    public static boolean enabled() {
        return HeartGramPrefs.prefs().getBoolean("ta_enabled", false)
                && !HeartGramPrefs.weakDeviceMode() && !HeartGramPrefs.reduceHeavyEffects()
                && (Build.VERSION.SDK_INT < 26 || ValueAnimator.areAnimatorsEnabled());
    }

    static int preset() {
        return clamp(HeartGramPrefs.prefs().getInt("ta_preset", 1), 0, 2);
    }

    static int character() {
        return clamp(HeartGramPrefs.prefs().getInt("ta_character", 3), 0, 3);
    }

    static int duration() {
        return clamp(HeartGramPrefs.prefs().getInt("ta_duration", 1), 0, 3);
    }

    static boolean deleteAnim() {
        return HeartGramPrefs.prefs().getBoolean("ta_delete", true);
    }

    static boolean blur() {
        return HeartGramPrefs.prefs().getBoolean("ta_blur", true);
    }

    /** Пресет перезаписывает всё ниже. */
    public static void applyPreset(int p) {
        android.content.SharedPreferences.Editor e = HeartGramPrefs.prefs().edit().putInt("ta_preset", p);
        if (p == 0) {
            e.putInt("ta_character", 0).putInt("ta_duration", 2).putBoolean("ta_blur", false);
        } else if (p == 1) {
            e.putInt("ta_character", 3).putInt("ta_duration", 1).putBoolean("ta_blur", true);
        } else {
            e.putInt("ta_character", 3).putInt("ta_duration", 3).putBoolean("ta_blur", true);
        }
        e.apply();
    }

    private static int clamp(int v, int a, int b) {
        return Math.max(a, Math.min(b, v));
    }

    /** Вешается на поле ввода сообщения. */
    public static void attach(EditText et) {
        if (et != null) {
            Watcher watcher = new Watcher(et);
            et.addTextChangedListener(watcher);
            et.addOnAttachStateChangeListener(watcher);
        }
    }

    // A visual effect must never split a surrogate, accent, flag or joined emoji,
    // or draw a raw character out of a replacement / spoiler span.
    private static boolean plainUnit(char c) {
        switch (Character.getType(c)) {
            case Character.SURROGATE:
            case Character.FORMAT:
            case Character.CONTROL:
            case Character.NON_SPACING_MARK:
            case Character.COMBINING_SPACING_MARK:
            case Character.ENCLOSING_MARK:
            case Character.OTHER_SYMBOL:
                return false;
            default:
                return true;
        }
    }

    private static boolean simpleRange(Editable text, int start, int end) {
        if (start < 0 || start >= end || end > text.length()) return false;
        int a = BaseInputConnection.getComposingSpanStart(text);
        int b = BaseInputConnection.getComposingSpanEnd(text);
        if (a >= 0 && b >= 0 && Math.min(a, b) < end && Math.max(a, b) > start) return false;
        if (end < text.length() && !plainUnit(text.charAt(end))) return false;
        if (start > 0 && text.charAt(start - 1) == '\u200d') return false;
        for (int i = start; i < end; i++) {
            if (!plainUnit(text.charAt(i))) return false;
        }
        for (CharacterStyle style : text.getSpans(start, end, CharacterStyle.class)) {
            if (!(style instanceof AppearSpan)) return false;
        }
        return true;
    }

    // Shared by the active effects of this editor only. No filter allocation per glyph/frame.
    private static final class BlurCache {
        private BlurMaskFilter[] filters;

        BlurMaskFilter get(float radius) {
            int i = Math.min(64, Math.round(radius * 4f));
            if (i <= 2) return null;
            if (filters == null) filters = new BlurMaskFilter[65];
            if (filters[i] == null) {
                filters[i] = new BlurMaskFilter(i / 4f, BlurMaskFilter.Blur.NORMAL);
            }
            return filters[i];
        }
    }

    private static final class Watcher extends AnimatorListenerAdapter implements TextWatcher, View.OnAttachStateChangeListener {
        private static final int MAX_ACTIVE = 6;
        private final EditText view;
        private final ArrayList<Animator> active = new ArrayList<>();
        private final BlurCache filters = new BlurCache();
        private Editable source;
        private Ghost pending;
        private int pendingAddStart = -1;
        private int pendingAddEnd;

        Watcher(EditText view) {
            this.view = view;
        }

        private boolean ready() {
            if (!view.isAttachedToWindow() || !view.isShown() || !view.hasFocus()
                    || !view.hasWindowFocus() || view.hasSelection()) return false;
            int type = view.getInputType();
            int variation = type & InputType.TYPE_MASK_VARIATION;
            if ((type & InputType.TYPE_MASK_CLASS) == InputType.TYPE_CLASS_NUMBER) {
                return variation != InputType.TYPE_NUMBER_VARIATION_PASSWORD;
            }
            return variation != InputType.TYPE_TEXT_VARIATION_PASSWORD
                    && variation != InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD
                    && variation != InputType.TYPE_TEXT_VARIATION_WEB_PASSWORD;
        }

        private void start(ValueAnimator animator) {
            if (active.size() >= MAX_ACTIVE) active.get(0).cancel();
            active.add(animator);
            animator.addListener(this);
            animator.start();
        }

        @Override
        public void onAnimationEnd(Animator animation) {
            active.remove(animation);
        }

        private void stop() {
            source = null;
            pending = null;
            pendingAddStart = -1;
            while (!active.isEmpty()) active.remove(active.size() - 1).cancel();
        }

        @Override
        public void onViewAttachedToWindow(View v) {}

        @Override
        public void onViewDetachedFromWindow(View v) {
            stop();
        }

        @Override
        public void beforeTextChanged(CharSequence s, int start, int count, int after) {
            pending = null;
            pendingAddStart = -1;
            source = null;
            if (!enabled() || !ready() || !(s instanceof Editable)) {
                if (!active.isEmpty()) stop();
                return;
            }
            source = (Editable) s;
            // Do not turn autocorrection, IME recomposition or a large clear into flying glyphs.
            if (after != 0 || count <= 0 || count > 32 || !deleteAnim() || MessageAnimations.comfort()
                    || !simpleRange(source, start, start + count)) return;
            Layout layout = view.getLayout();
            if (layout == null || layout.getText() != s) return;
            try {
                // A following glyph immediately occupies the deleted character's
                // slot. Do not paint a second letter over it while editing a word.
                int end = start + count;
                if (end < s.length() && !Character.isWhitespace(s.charAt(end))
                        && layout.getLineForOffset(start) == layout.getLineForOffset(end)) return;
                Ghost g = new Ghost(this, count);
                // ViewOverlay draws on the editor's already scrolled canvas.
                // Keep glyphs in layout coordinates, just like the remaining text.
                float dx = view.getTotalPaddingLeft();
                float dy = view.getTotalPaddingTop();
                for (int i = start; i < start + count; i++) {
                    char c = s.charAt(i);
                    if (Character.isWhitespace(c)) continue;
                    int line = layout.getLineForOffset(i);
                    // The native layout owns bidi shaping; never redraw a joined run letter by letter.
                    if (layout.getParagraphDirection(line) != Layout.DIR_LEFT_TO_RIGHT || layout.isRtlCharAt(i)) return;
                    g.add(c, layout.getPrimaryHorizontal(i) + dx, layout.getLineBaseline(line) + dy);
                }
                if (g.n > 0) pending = g;
            } catch (IndexOutOfBoundsException ignored) {
                // A stale layout during relayout is not a reason to interrupt editing.
            }
        }

        @Override
        public void onTextChanged(CharSequence s, int start, int before, int count) {
            if (source == null) return;
            if (source != s || !enabled() || !ready() || (before > 0 && count > 0)) {
                // setText swaps buffers. An IME replacement may keep the same buffer and
                // retain the previous letter's span over a newly corrected word.
                stop();
                return;
            }
            if (pending != null) {
                Ghost g = pending;
                pending = null;
                g.start(DURATION_MS[duration()], blur());
            }
            if (count > 0 && count <= 80) {
                pendingAddStart = start;
                pendingAddEnd = start + count;
            }
        }

        @Override
        public void afterTextChanged(Editable s) {
            int from = pendingAddStart;
            int to = pendingAddEnd;
            Editable original = source;
            source = null;
            pendingAddStart = -1;
            if (s == null || original != s || from < 0 || !enabled() || !ready()) return;
            if (!simpleRange(s, from, to)) {
                // A combining mark can extend a previously animated letter.
                stop();
                return;
            }
            boolean comfort = MessageAnimations.comfort();
            AppearSpan span = new AppearSpan(comfort ? 0 : character(),
                    !comfort && blur() ? filters : null, view.getTextSize(), comfort);
            ValueAnimator a = ValueAnimator.ofFloat(0f, 1f);
            a.setDuration(comfort ? 120 : DURATION_MS[duration()]);
            a.addUpdateListener(v -> {
                int lo = s.getSpanStart(span);
                int hi = s.getSpanEnd(span);
                if (!ready() || HeartGramPrefs.reduceHeavyEffects() || view.getText() != s || lo < 0 || hi <= lo || hi > s.length()) {
                    v.cancel();
                    return;
                }
                span.progress = (float) v.getAnimatedValue();
                // Rebind only our own visual span, never a keyboard composing or formatting span.
                s.setSpan(span, lo, hi, Spannable.SPAN_EXCLUSIVE_EXCLUSIVE);
            });
            a.addListener(new AnimatorListenerAdapter() {
                @Override
                public void onAnimationEnd(Animator animation) {
                    span.progress = 1f;
                    s.removeSpan(span);
                    view.invalidate();
                }
            });
            s.setSpan(span, from, to, Spannable.SPAN_EXCLUSIVE_EXCLUSIVE);
            start(a);
        }
    }

    /** Стёртые буквы плавно исчезают на своей строке. */
    static final class Ghost extends android.graphics.drawable.Drawable {
        private final EditText view;
        private final TextPaint paint;
        private final Watcher owner;
        private final char[] chars;
        private final float[] pos;
        private int n;
        private float progress;
        private boolean blur;

        Ghost(Watcher owner, int capacity) {
            this.owner = owner;
            this.view = owner.view;
            chars = new char[capacity];
            pos = new float[capacity * 2];
            this.paint = new TextPaint(view.getPaint());
            paint.setColor(view.getCurrentTextColor());
        }

        void add(char c, float x, float y) {
            chars[n] = c;
            pos[2 * n] = x;
            pos[2 * n + 1] = y;
            n++;
        }

        void start(int duration, boolean blur) {
            this.blur = blur;
            int left = view.getScrollX(), top = view.getScrollY();
            setBounds(left, top, left + view.getWidth(), top + view.getHeight());
            view.getOverlay().add(this);
            ValueAnimator a = ValueAnimator.ofFloat(0f, 1f);
            // много букв (свайп по Backspace): волна дольше, но не затягивается
            a.setDuration(Math.max(120, (int) (duration * 0.55f)) + Math.min(n, 40) * 5); // коротко: буква не «висит»
            a.addUpdateListener(v -> {
                if (!owner.ready() || HeartGramPrefs.reduceHeavyEffects()) {
                    v.cancel();
                    return;
                }
                progress = (float) v.getAnimatedValue();
                invalidateSelf();
            });
            a.addListener(new AnimatorListenerAdapter() {
                @Override
                public void onAnimationEnd(Animator animation) {
                    view.getOverlay().remove(Ghost.this);
                }
            });
            owner.start(a);
        }

        @Override
        public void draw(android.graphics.Canvas canvas) {
            float size = view.getTextSize();
            int baseAlpha = Color.alpha(view.getCurrentTextColor());
            // волна справа налево: последняя буква уходит первой, как их стирает палец
            float spread = n > 1 ? Math.min(0.45f, 0.025f * n) : 0f;
            float window = 1f - spread;
            for (int i = 0; i < n; i++) {
                float delay = n > 1 ? spread * (n - 1 - i) / (n - 1) : 0f;
                float p = Math.max(0f, Math.min(1f, (progress - delay) / window));
                float eased = 1f - (1f - p) * (1f - p) * (1f - p); // сразу тает, к концу замедляется
                int alpha = (int) (baseAlpha * (1f - eased));
                if (alpha <= 0) {
                    continue;
                }
                paint.setAlpha(alpha);
                if (blur) paint.setMaskFilter(owner.filters.get(size * 0.14f * eased));
                float x = pos[2 * i], y = pos[2 * i + 1];
                canvas.drawText(chars, i, 1, x, y, paint);
            }
        }

        @Override
        public void setAlpha(int alpha) {
        }

        @Override
        public void setColorFilter(android.graphics.ColorFilter colorFilter) {
        }

        @Override
        public int getOpacity() {
            return android.graphics.PixelFormat.TRANSLUCENT;
        }
    }

    /** Буква в процессе появления: прозрачность, сдвиг и размытие по прогрессу. */
    static final class AppearSpan extends CharacterStyle implements UpdateAppearance, NoCopySpan {
        float progress;
        private final int character;
        private final BlurCache filters;
        private final float size;
        private final boolean comfort;

        AppearSpan(int character, BlurCache filters, float size, boolean comfort) {
            this.character = character;
            this.filters = filters;
            this.size = size;
            this.comfort = comfort;
        }

        @Override
        public void updateDrawState(TextPaint tp) {
            float p = Math.max(0f, Math.min(1f, progress));
            float eased = 1f - (1f - p) * (1f - p);
            tp.setAlpha((int) (tp.getAlpha() * (comfort ? 0.65f + 0.35f * eased : eased)));
            float shift;
            switch (character) {
                case 1:
                    shift = -size * 0.25f * (1f - eased); // снизу вверх
                    break;
                case 2:
                    shift = size * 0.25f * (1f - eased); // сверху вниз
                    break;
                case 3: {
                    float t = p - 1f;
                    float over = t * t * (2.6f * t + 1.6f) + 1f; // перелёт
                    shift = -size * 0.25f * (1f - over);
                    break;
                }
                default:
                    shift = 0;
            }
            // This effect only runs on plain text. Repeated shaping passes must not add
            // the same displacement again when they reuse a TextPaint.
            tp.baselineShift = -Math.round(shift);
            if (filters != null && p < 1f) {
                BlurMaskFilter filter = filters.get(size * 0.18f * (1f - eased));
                if (filter != null) tp.setMaskFilter(filter);
            }
        }
    }
}
