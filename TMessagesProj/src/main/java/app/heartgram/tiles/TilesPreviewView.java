package app.heartgram.tiles;

import static app.exteraless.appearance.FoldersPreviewCell.TAB_ALL;
import static app.exteraless.appearance.FoldersPreviewCell.TAB_BOTS;
import static app.exteraless.appearance.FoldersPreviewCell.TAB_CHANNELS;
import static app.exteraless.appearance.FoldersPreviewCell.TAB_GROUPS;
import static app.heartgram.HeartGramLabels.tr;
import static org.telegram.messenger.AndroidUtilities.dp;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.Rect;
import android.text.TextPaint;
import android.text.TextUtils;
import android.view.View;
import android.widget.LinearLayout;

import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.LocaleController;
import org.telegram.messenger.SharedConfig;
import org.telegram.ui.ActionBar.Theme;
import org.telegram.ui.Components.AvatarDrawable;
import org.telegram.ui.Components.CubicBezierInterpolator;

import app.exteraless.appearance.AppearanceConfig;
import app.exteraless.appearance.FoldersPreviewCell;

/** A local folder switcher. Never read an account's messages or fetch its photos for a settings sample. */
public final class TilesPreviewView extends LinearLayout {
    private final FoldersPreviewCell folders;
    private final Rows rows;

    public TilesPreviewView(Context context, Theme.ResourcesProvider provider) {
        super(context);
        setOrientation(VERTICAL);
        rows = new Rows(context, provider);
        folders = new FoldersPreviewCell(context, provider, rows::showPage);
        addView(folders, new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT));
        addView(rows, new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT));
    }

    public void refresh() {
        folders.refresh();
        rows.refresh();
    }

    public void refreshTiles() {
        rows.refresh();
    }

    private static final class Sample {
        final String name, message, time, count;
        final AvatarDrawable avatar;
        String displayName, displayMessage;
        float timeWidth, badgeWidth, countShift;

        Sample(Theme.ResourcesProvider provider, int color, String name, String message, String time, String count) {
            this.name = name;
            this.message = message;
            this.time = time;
            this.count = count;
            avatar = new AvatarDrawable(provider);
            avatar.setTextSize(dp(17));
            avatar.setInfo(color, name, null);
        }
    }

    private static final class Rows extends View {
        private final Theme.ResourcesProvider provider;
        private final Paint card = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Path path = new Path();
        private final Rect bounds = new Rect();
        private final TextPaint name = label(16, true);
        private final TextPaint body = label(14, false);
        private final TextPaint date = label(12, false);
        private final TextPaint number = label(13, true);
        private final Sample[][] pages = new Sample[4][];
        private final int avatarSize = dp(46);
        private final int rowHeight;
        private final float nameY, bodyY, timeY, countY;
        private final int badgeHeight;
        private int currentPage = TAB_ALL;
        private int measuredGap = -1;
        private boolean tiled;

        private static TextPaint label(int size, boolean bold) {
            TextPaint paint = new TextPaint(Paint.ANTI_ALIAS_FLAG);
            paint.setTypeface(bold ? AndroidUtilities.bold() : AndroidUtilities.regular());
            paint.setTextSize(dp(size));
            return paint;
        }

        Rows(Context context, Theme.ResourcesProvider provider) {
            super(context);
            this.provider = provider;
            number.setTextAlign(Paint.Align.CENTER);
            float top = Math.max(name.descent() - name.ascent(), date.descent() - date.ascent());
            badgeHeight = Math.max(dp(20), (int) Math.ceil(number.descent() - number.ascent()) + dp(2));
            float bottom = Math.max(body.descent() - body.ascent(), badgeHeight);
            rowHeight = Math.max(dp(64), (int) Math.ceil(top + bottom) + dp(19));
            float line1 = (rowHeight - bottom - dp(3)) / 2f;
            countY = (rowHeight + top + dp(3)) / 2f;
            nameY = line1 - (name.ascent() + name.descent()) / 2f;
            timeY = line1 - (date.ascent() + date.descent()) / 2f;
            bodyY = countY - (body.ascent() + body.descent()) / 2f;

            Sample photos = new Sample(provider, 4, tr("Фотоклуб", "Photo club"),
                    tr("Саша: Собрались у моста", "Alex: We’re at the bridge"), "12:04", "3");
            Sample channel = new Sample(provider, 1, tr("Город", "City guide"),
                    tr("Выставки этого месяца", "Exhibitions this month"), "11:56", "12");
            Sample weather = new Sample(provider, 2, tr("Прогноз погоды", "Weather"),
                    tr("Солнечно, +18 °C", "Sunny, 18 °C"), "09:17", "");
            pages[TAB_ALL] = new Sample[]{photos, channel, weather};
            pages[TAB_GROUPS] = new Sample[]{photos,
                    new Sample(provider, 5, tr("Выходные", "Weekend"), tr("Аня: Увидимся в субботу!", "Ann: See you Saturday!"), "10:30", ""),
                    new Sample(provider, 6, tr("Книжный клуб", "Book club"), tr("Миша: Отличный выбор", "Mike: Great choice"), "08:40", "")};
            pages[TAB_CHANNELS] = new Sample[]{channel,
                    new Sample(provider, 3, tr("Дизайн", "Design"), tr("Палитра недели", "Palette of the week"), "11:20", ""),
                    new Sample(provider, 0, tr("Путешествия", "Travel"), tr("Поездом в горы", "A train to the mountains"), "08:12", "")};
            pages[TAB_BOTS] = new Sample[]{weather,
                    new Sample(provider, 0, tr("Заметки", "Notes"), tr("Список сохранён", "List saved"), "09:05", ""),
                    new Sample(provider, 5, tr("Напоминания", "Reminders"), tr("Встреча в 15:00", "Meeting at 15:00"), "08:11", "")};
            refresh();
        }

        void showPage(int page) {
            if (page == currentPage || page < 0 || page >= pages.length) return;
            boolean forward = page > currentPage;
            currentPage = page;
            animate().cancel();
            setAlpha(1f);
            setTranslationX(0);
            layoutSamples(getWidth());
            if (isShown() && isLaidOut() && SharedConfig.animationsEnabled()) {
                setTranslationX(dp(10) * (forward != LocaleController.isRTL ? 1 : -1));
                setAlpha(.64f);
                animate().alpha(1f).translationX(0).setDuration(180)
                        .setInterpolator(CubicBezierInterpolator.EASE_OUT_QUINT).start();
            }
            invalidate();
        }

        @Override protected void onDetachedFromWindow() {
            animate().cancel();
            setAlpha(1f);
            setTranslationX(0);
            super.onDetachedFromWindow();
        }

        void refresh() {
            boolean enabled = ChatTiles.enabled();
            int gap = enabled ? ChatTiles.gap() : 0;
            if (tiled != enabled || measuredGap != gap) {
                tiled = enabled;
                measuredGap = gap;
                requestLayout();
            }
            invalidate();
        }

        private int inset() {
            return tiled ? dp(ChatTiles.SIDE_DP) : 0;
        }

        private int topGap(int index) {
            if (!tiled) return 0;
            return dp(measuredGap / 2f + (index < 2 ? ChatTiles.GROUP_GAP_DP : 0)
                    + (index == 0 ? ChatTiles.LIST_TOP_DP : 0));
        }

        private int bottomGap(int index) {
            if (!tiled) return 0;
            return dp(measuredGap / 2f + (index == 1 ? 0 : ChatTiles.GROUP_GAP_DP));
        }

        @Override protected void onMeasure(int widthSpec, int heightSpec) {
            int height = dp(8);
            for (int i = 0; i < pages[currentPage].length; i++) {
                height += topGap(i) + rowHeight + bottomGap(i);
            }
            int width = MeasureSpec.getSize(widthSpec);
            layoutSamples(width);
            setMeasuredDimension(width, resolveSize(height, heightSpec));
        }

        private void layoutSamples(int width) {
            int available = width - 2 * inset() - dp(36) - avatarSize;
            int round = Math.round(avatarSize * .5f * (1 - AppearanceConfig.avatarSquareness()));
            for (Sample sample : pages[currentPage]) {
                sample.avatar.setRoundRadius(round);
                sample.timeWidth = date.measureText(sample.time);
                sample.badgeWidth = 0;
                if (!sample.count.isEmpty()) {
                    sample.badgeWidth = Math.max(badgeHeight, number.measureText(sample.count) + dp(12));
                    number.getTextBounds(sample.count, 0, sample.count.length(), bounds);
                    sample.countShift = -bounds.exactCenterY();
                }
                sample.displayName = fit(sample.name, name, available - sample.timeWidth - dp(8));
                sample.displayMessage = fit(sample.message, body, available - sample.badgeWidth - dp(8));
            }
        }

        private static String fit(String text, TextPaint paint, float width) {
            return width <= 0 ? "" : TextUtils.ellipsize(text, paint, width, TextUtils.TruncateAt.END).toString();
        }

        @Override protected void onDraw(Canvas canvas) {
            if (AppearanceConfig.sectionRadius() <= 0) {
                canvas.drawColor(Theme.getColor(Theme.key_windowBackgroundWhite, provider));
            }
            name.setColor(Theme.getColor(Theme.key_chats_name, provider));
            body.setColor(Theme.getColor(Theme.key_chats_message, provider));
            date.setColor(Theme.getColor(Theme.key_chats_date, provider));
            number.setColor(Theme.getColor(Theme.key_chats_unreadCounterText, provider));
            int background = ChatTiles.tileColor();
            int badge = Theme.getColor(Theme.key_chats_unreadCounter, provider);
            int radius = ChatTiles.radius();
            float big = dp(radius), small = dp(Math.min(ChatTiles.INNER_RADIUS_DP, radius));
            boolean rtl = LocaleController.isRTL;
            int edge = inset() + dp(12);
            int avatarX = rtl ? getWidth() - edge - avatarSize : edge;
            int textEdge = edge + avatarSize + dp(12);
            int end = rtl ? edge : getWidth() - edge;
            int start = rtl ? getWidth() - textEdge : textEdge;
            name.setTextAlign(rtl ? Paint.Align.RIGHT : Paint.Align.LEFT);
            body.setTextAlign(name.getTextAlign());
            Sample[] items = pages[currentPage];
            int y = 0;
            for (int i = 0; i < items.length; i++) {
                Sample item = items[i];
                y += topGap(i);
                if (tiled) {
                    card.setColor(background);
                    path.rewind();
                    // A pinned chat followed by two adjacent regular chats.
                    ChatTiles.roundPath(path, inset(), y, getWidth() - inset(), y + rowHeight,
                            i < 2 ? big : small, i == 1 ? small : big);
                    canvas.drawPath(path, card);
                }
                int ay = y + (rowHeight - avatarSize) / 2;
                item.avatar.setBounds(avatarX, ay, avatarX + avatarSize, ay + avatarSize);
                item.avatar.draw(canvas);
                canvas.drawText(item.displayName, start, y + nameY, name);
                canvas.drawText(item.displayMessage, start, y + bodyY, body);
                canvas.drawText(item.time, rtl ? end : end - item.timeWidth, y + timeY, date);
                if (item.badgeWidth > 0) {
                    float x = rtl ? end : end - item.badgeWidth;
                    float cy = y + countY, r = badgeHeight / 2f;
                    card.setColor(badge);
                    canvas.drawRoundRect(x, cy - r, x + item.badgeWidth, cy + r, r, r, card);
                    canvas.drawText(item.count, x + item.badgeWidth / 2f, cy + item.countShift, number);
                }
                y += rowHeight + bottomGap(i);
            }
        }
    }
}
