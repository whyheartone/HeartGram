package app.exteraless.chats;

import app.heartgram.Haptics;
import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.PorterDuff;
import android.graphics.PorterDuffColorFilter;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.drawable.Drawable;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.HapticFeedbackConstants;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;

import androidx.core.content.ContextCompat;
import androidx.core.graphics.ColorUtils;

import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.LocaleController;
import org.telegram.messenger.MediaDataController;
import org.telegram.messenger.R;
import org.telegram.messenger.SharedConfig;
import org.telegram.messenger.UserConfig;
import org.telegram.tgnet.TLRPC;
import org.telegram.tgnet.tl.TL_stars;
import org.telegram.tlgen.*;
import org.telegram.ui.ActionBar.BaseFragment;
import org.telegram.ui.ActionBar.MessageDrawable;
import org.telegram.ui.ActionBar.Theme;
import org.telegram.ui.Components.AnimatedEmojiDrawable;
import org.telegram.ui.Components.Easings;
import org.telegram.ui.Components.LayoutHelper;
import org.telegram.ui.Components.Reactions.ReactionsLayoutInBubble;
import org.telegram.ui.SelectAnimatedEmojiDialog;

import java.util.ArrayList;
import java.util.List;

import xyz.nextalone.nagram.NaConfig;

/**
 * Превью двойного тапа: два пузыря с анимированной реакцией и иконкой действия.
 * Порт компонента exteraGram (10.10.1), адаптирован под индексы действий NagramX
 * ({@link xyz.nextalone.nagram.helper.DoubleTap}).
 */
public class DoubleTapCell extends LinearLayout {

    private final RectF rect = new RectF();
    private final Paint fillPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint outlinePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint circleOutlinePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Rect bubbleBounds = new Rect();
    private PorterDuffColorFilter iconFilter;
    private int iconTint;

    private final MessageDrawable[] messages = new MessageDrawable[]{
            new MessageDrawable(MessageDrawable.TYPE_TEXT, false, false),
            new MessageDrawable(MessageDrawable.TYPE_TEXT, true, false)
    };

    // Иконки по индексам действий NagramX DoubleTap (0..10).
    private static final int[] doubleTapIcons = new int[]{
            R.drawable.msg_block,          // 0 NONE
            R.drawable.msg_reactions,      // 1 SEND_REACTIONS
            R.drawable.msg_reactions2,     // 2 SHOW_REACTIONS
            R.drawable.msg_translate,      // 3 TRANSLATE
            R.drawable.msg_reply_small,    // 4 REPLY
            R.drawable.msg_saved,          // 5 SAVE
            R.drawable.msg_repeat,         // 6 REPEAT
            R.drawable.msg_copy,           // 7 REPEAT_AS_COPY
            R.drawable.msg_edit,           // 8 EDIT
            R.drawable.msg_translate,      // 9 TRANSLATE_LLM
            R.drawable.msg_delete,         // 10 DELETE
            R.drawable.msg_forward,
            R.drawable.msg_download
    };

    private static final int DURATION_MS = 1630;
    private final ValueAnimator[] animator = new ValueAnimator[2];
    private final float[] circleSizeProgress = new float[4];
    private final float[] iconChangingProgress = new float[2];
    private final float[] circleProgress = new float[4];
    private final Drawable[] icons = new Drawable[2];
    private final int[] visibleIcon = new int[2], targetIcon = new int[2];
    private final float[] fadeFrom = new float[2];
    private final boolean[] feedbackPending = new boolean[2];

    private final FrameLayout preview;

    private static int iconFor(int action) {
        return action >= 0 && action < doubleTapIcons.length ? doubleTapIcons[action] : doubleTapIcons[0];
    }

    private static int incomingAction() {
        return NaConfig.INSTANCE.getDoubleTapAction().Int();
    }

    private static int outgoingAction() {
        return NaConfig.INSTANCE.getDoubleTapActionOut().Int();
    }

    public DoubleTapCell(Context context) {
        super(context);
        setOrientation(VERTICAL);
        setBackgroundColor(Theme.getColor(Theme.key_windowBackgroundWhite));
        setPadding(AndroidUtilities.dp(13), 0, AndroidUtilities.dp(13), AndroidUtilities.dp(10));

        outlinePaint.setStyle(Paint.Style.STROKE);
        outlinePaint.setColor(ColorUtils.setAlphaComponent(Theme.getColor(Theme.key_switchTrack), 0x3F));
        outlinePaint.setStrokeWidth(Math.max(2, AndroidUtilities.dp(1f)));
        circleOutlinePaint.setStyle(Paint.Style.STROKE);

        preview = new FrameLayout(context) {
            @Override
            protected void onDraw(Canvas canvas) {
                int color = Theme.getColor(Theme.key_switchTrack);
                int r = Color.red(color);
                int g = Color.green(color);
                int b = Color.blue(color);

                updateIconTint();

                float stroke = outlinePaint.getStrokeWidth() / 2;
                fillPaint.setColor(Color.argb(20, r, g, b));

                int save = canvas.save();
                for (int i = 0; i < 2; i++) {
                    if (i == 0) {
                        rect.set(stroke + AndroidUtilities.dp(8), stroke + AndroidUtilities.dp(10), getMeasuredWidth() / 2f - AndroidUtilities.dp(8) - stroke, AndroidUtilities.dp(75) - stroke);
                    } else {
                        canvas.translate(0, AndroidUtilities.dp(80));
                        rect.set(stroke + getMeasuredWidth() / 2f + AndroidUtilities.dp(8), stroke + AndroidUtilities.dp(5), getMeasuredWidth() - AndroidUtilities.dp(8) - stroke, AndroidUtilities.dp(70) - stroke);
                    }
                    rect.round(bubbleBounds);
                    messages[i].setBounds(bubbleBounds);
                    messages[i].draw(canvas, fillPaint);
                    messages[i].draw(canvas, outlinePaint);

                    int x = (1 + 2 * i) * getMeasuredWidth() / 4;
                    float y = getMeasuredHeight() / 4f + AndroidUtilities.dpf2(i == 0 ? 3f : -2f);
                    for (int j = 0; j < 2; j++) {
                        int index = i + 2 * j;
                        float strength = circleProgress[index];
                        if (strength <= 0f) continue;
                        circleOutlinePaint.setColor(ColorUtils.blendARGB(0, Color.argb(76, r, g, b), strength));
                        circleOutlinePaint.setStrokeWidth(AndroidUtilities.dp(1.5f) * strength * strength);
                        canvas.drawCircle(x, y, AndroidUtilities.dp(25 - 6 * j) * circleSizeProgress[index], circleOutlinePaint);
                    }

                    Drawable icon = icons[i];
                    if (icon == null || iconChangingProgress[i] <= 0f) continue;
                    int radius = AndroidUtilities.dp(12) + AndroidUtilities.dp(4 - 4 * iconChangingProgress[i]);
                    icon.setBounds(x - radius, (int) y - radius, x + radius, (int) y + radius);
                    icon.setAlpha(Math.round(255 * iconChangingProgress[i]));
                    icon.draw(canvas);
                }
                canvas.restoreToCount(save);
            }
        };
        preview.setWillNotDraw(false);
        addView(preview, LayoutHelper.createFrame(LayoutHelper.MATCH_PARENT, LayoutHelper.MATCH_PARENT));
        updateIcons(0, false);
    }

    private void updateIconTint() {
        int tint = Theme.getColor(Theme.key_chats_menuItemIcon);
        if (iconFilter != null && iconTint == tint) return;
        iconTint = tint;
        iconFilter = new PorterDuffColorFilter(tint, PorterDuff.Mode.MULTIPLY);
        for (Drawable icon : icons) if (icon != null) icon.setColorFilter(iconFilter);
    }

    private void showTarget(int side) {
        if (visibleIcon[side] == targetIcon[side]) return;
        visibleIcon[side] = targetIcon[side];
        Drawable icon = ContextCompat.getDrawable(getContext(), visibleIcon[side]);
        icons[side] = icon == null ? null : icon.mutate();
        if (icons[side] != null) icons[side].setColorFilter(iconFilter);
    }

    private static float ease(float fraction) {
        if (fraction <= 0f) return 0f;
        if (fraction >= 1f) return 1f;
        return Easings.easeInOutQuad.getInterpolation(fraction);
    }

    // One timeline per side. Restarting a preview must not finish the other side's rings.
    private void updateFrame(int side, float ms) {
        if (ms < 250f) {
            iconChangingProgress[side] = fadeFrom[side] * (1f - ease(ms / 250f));
        } else {
            showTarget(side);
            iconChangingProgress[side] = ease((ms - 250f) / 250f);
        }
        for (int ring = 0; ring < 2; ring++) {
            int index = side + 2 * ring;
            circleSizeProgress[index] = ease((ms - ring * 60) / 1300f);
            float pulse = (ms - 150 - ring * 80) / 700f;
            circleProgress[index] = pulse < 1f ? ease(pulse) : 1f - ease(pulse - 1f);
        }
        if (ms >= 500f && feedbackPending[side]) {
            feedbackPending[side] = false;
            if (isShown()) Haptics.replace(this, Haptics.Action.REACTION, HapticFeedbackConstants.KEYBOARD_TAP,
                    HapticFeedbackConstants.FLAG_IGNORE_GLOBAL_SETTING);
        }
        preview.invalidate();
    }

    public void updateIcons(int inv, boolean animate) {
        animate = animate && isAttachedToWindow() && SharedConfig.animationsEnabled();
        for (int i = 0; i < 2; i++) {
            if (i == 0 && inv == 2 || i == 1 && inv == 1) continue;
            if (animator[i] != null) animator[i].cancel();
            targetIcon[i] = iconFor(i == 0 ? incomingAction() : outgoingAction());
            feedbackPending[i] = animate;
            if (!animate) {
                updateFrame(i, DURATION_MS);
                continue;
            }
            if (animator[i] == null) {
                final int side = i;
                animator[i] = ValueAnimator.ofFloat(0f, 1f).setDuration(DURATION_MS);
                animator[i].setInterpolator(null);
                animator[i].addUpdateListener(a -> updateFrame(side, a.getAnimatedFraction() * DURATION_MS));
            }
            fadeFrom[i] = iconChangingProgress[i];
            // A reused animator can retain a seek position after an interrupted preview.
            animator[i].setCurrentPlayTime(0);
            animator[i].start();
        }
    }

    @Override protected void onDetachedFromWindow() {
        for (int i = 0; i < 2; i++) {
            if (animator[i] == null || !animator[i].isStarted()) continue;
            animator[i].cancel();
            feedbackPending[i] = false;
            updateFrame(i, DURATION_MS);
        }
        super.onDetachedFromWindow();
    }

    @Override
    public void invalidate() {
        super.invalidate();
        if (preview != null) {
            preview.invalidate();
        }
    }

    @Override
    protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        canvas.drawLine(LocaleController.isRTL ? 0 : AndroidUtilities.dp(21), getMeasuredHeight() - 1, getMeasuredWidth() - (LocaleController.isRTL ? AndroidUtilities.dp(21) : 0), getMeasuredHeight() - 1, Theme.dividerPaint);
    }

    @Override
    protected void onMeasure(int widthMeasureSpec, int heightMeasureSpec) {
        super.onMeasure(MeasureSpec.makeMeasureSpec(MeasureSpec.getSize(widthMeasureSpec), MeasureSpec.EXACTLY), MeasureSpec.makeMeasureSpec(AndroidUtilities.dp(170), MeasureSpec.EXACTLY));
    }

    /** Строка «Quick Reactions» с выбором реакции для двойного тапа. */
    public static class SetReactionCell extends FrameLayout {

        private final AnimatedEmojiDrawable.SwapAnimatedEmojiDrawable imageDrawable;

        public SetReactionCell(Context context) {
            super(context);
            setBackgroundColor(Theme.getColor(Theme.key_windowBackgroundWhite));

            TextView textView = new TextView(context);
            textView.setTypeface(org.telegram.messenger.AndroidUtilities.regular());
            textView.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 16);
            textView.setTextColor(Theme.getColor(Theme.key_windowBackgroundWhiteBlackText));
            textView.setText(LocaleController.getString(R.string.DoubleTapSetting));
            addView(textView, LayoutHelper.createFrame(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT, Gravity.CENTER_VERTICAL | Gravity.FILL_HORIZONTAL, 20, 0, 48, 0));

            imageDrawable = new AnimatedEmojiDrawable.SwapAnimatedEmojiDrawable(this, AndroidUtilities.dp(24));
        }

        public void update(boolean animated) {
            String reactionString = MediaDataController.getInstance(UserConfig.selectedAccount).getDoubleTapReaction();
            if (reactionString != null && reactionString.startsWith("animated_")) {
                try {
                    long documentId = Long.parseLong(reactionString.substring(9));
                    imageDrawable.set(documentId, animated);
                    return;
                } catch (Exception ignore) {
                }
            }
            TLGen_AvailableReaction reaction = MediaDataController.getInstance(UserConfig.selectedAccount).getReactionsMap().get(reactionString);
            if (reaction != null) {
                imageDrawable.set(reaction.static_icon, animated);
            }
        }

        public void updateImageBounds() {
            imageDrawable.setBounds(
                    getWidth() - imageDrawable.getIntrinsicWidth() - AndroidUtilities.dp(21),
                    (getHeight() - imageDrawable.getIntrinsicHeight()) / 2,
                    getWidth() - AndroidUtilities.dp(21),
                    (getHeight() + imageDrawable.getIntrinsicHeight()) / 2
            );
        }

        @Override
        protected void dispatchDraw(Canvas canvas) {
            super.dispatchDraw(canvas);
            updateImageBounds();
            imageDrawable.draw(canvas);
        }

        @Override
        protected void onMeasure(int widthMeasureSpec, int heightMeasureSpec) {
            super.onMeasure(
                    MeasureSpec.makeMeasureSpec(MeasureSpec.getSize(widthMeasureSpec), MeasureSpec.EXACTLY),
                    MeasureSpec.makeMeasureSpec(AndroidUtilities.dp(50), MeasureSpec.EXACTLY)
            );
        }

        @Override
        protected void onDetachedFromWindow() {
            super.onDetachedFromWindow();
            imageDrawable.detach();
        }

        @Override
        protected void onAttachedToWindow() {
            super.onAttachedToWindow();
            imageDrawable.attach();
        }

        public static SelectAnimatedEmojiDialog.SelectAnimatedEmojiDialogWindow selectAnimatedEmojiDialog;

        public static void showSelectStatusDialog(SetReactionCell cell, BaseFragment fragment) {
            if (selectAnimatedEmojiDialog != null) {
                return;
            }
            final SelectAnimatedEmojiDialog.SelectAnimatedEmojiDialogWindow[] popup = new SelectAnimatedEmojiDialog.SelectAnimatedEmojiDialogWindow[1];
            int xoff = 0, yoff = 0;
            AnimatedEmojiDrawable.SwapAnimatedEmojiDrawable scrimDrawable = null;
            View scrimDrawableParent = null;
            if (cell != null) {
                scrimDrawable = cell.imageDrawable;
                scrimDrawableParent = cell;
                if (cell.imageDrawable != null) {
                    cell.imageDrawable.play();
                    cell.updateImageBounds();
                    AndroidUtilities.rectTmp2.set(cell.imageDrawable.getBounds());
                    yoff = -(cell.getHeight() - AndroidUtilities.rectTmp2.centerY()) - AndroidUtilities.dp(16);
                    int popupWidth = (int) Math.min(AndroidUtilities.dp(340 - 16), AndroidUtilities.displaySize.x * .95f);
                    xoff = AndroidUtilities.rectTmp2.centerX() - (AndroidUtilities.displaySize.x - popupWidth);
                }
            }
            SelectAnimatedEmojiDialog popupLayout = new SelectAnimatedEmojiDialog(fragment, fragment.getContext(), false, xoff, SelectAnimatedEmojiDialog.TYPE_SET_DEFAULT_REACTION, null) {
                @Override
                protected void onEmojiSelected(View emojiView, Long documentId, TLRPC.Document document, TL_stars.TL_starGiftUnique gift, Integer until) {
                    if (documentId == null) {
                        return;
                    }
                    MediaDataController.getInstance(UserConfig.selectedAccount).setDoubleTapReaction("animated_" + documentId);
                    if (cell != null) {
                        cell.update(true);
                    }
                    if (popup[0] != null) {
                        selectAnimatedEmojiDialog = null;
                        popup[0].dismiss();
                    }
                }

                @Override
                protected void onReactionClick(ImageViewEmoji emoji, ReactionsLayoutInBubble.VisibleReaction reaction) {
                    MediaDataController.getInstance(UserConfig.selectedAccount).setDoubleTapReaction(reaction.emojicon);
                    if (cell != null) {
                        cell.update(true);
                    }
                    if (popup[0] != null) {
                        selectAnimatedEmojiDialog = null;
                        popup[0].dismiss();
                    }
                }
            };
            String selectedReaction = MediaDataController.getInstance(UserConfig.selectedAccount).getDoubleTapReaction();
            if (selectedReaction != null && selectedReaction.startsWith("animated_")) {
                try {
                    popupLayout.setSelected(Long.parseLong(selectedReaction.substring(9)));
                } catch (Exception ignored) {
                }
            }
            List<TLGen_AvailableReaction> availableReactions = MediaDataController.getInstance(UserConfig.selectedAccount).getReactionsList();
            ArrayList<ReactionsLayoutInBubble.VisibleReaction> reactions = new ArrayList<>(20);
            for (int i = 0; i < availableReactions.size(); ++i) {
                ReactionsLayoutInBubble.VisibleReaction reaction = new ReactionsLayoutInBubble.VisibleReaction();
                TLGen_AvailableReaction tlreaction = availableReactions.get(i);
                reaction.emojicon = tlreaction.reaction;
                reactions.add(reaction);
            }
            popupLayout.setRecentReactions(reactions);
            popupLayout.setSaveState(3);
            popupLayout.setScrimDrawable(scrimDrawable, scrimDrawableParent);
            popup[0] = selectAnimatedEmojiDialog = new SelectAnimatedEmojiDialog.SelectAnimatedEmojiDialogWindow(popupLayout, LayoutHelper.WRAP_CONTENT, LayoutHelper.WRAP_CONTENT) {
                @Override
                public void dismiss() {
                    super.dismiss();
                    selectAnimatedEmojiDialog = null;
                }
            };
            popup[0].showAsDropDown(cell, 0, yoff, Gravity.TOP | Gravity.RIGHT);
            popup[0].dimBehind();
        }
    }
}
