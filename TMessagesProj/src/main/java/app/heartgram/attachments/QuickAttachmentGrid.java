package app.heartgram.attachments;

import static org.telegram.messenger.AndroidUtilities.dp;
import static org.telegram.messenger.LocaleController.getString;
import static org.telegram.messenger.LocaleController.formatString;

import android.app.Activity;
import android.content.Context;
import android.graphics.Color;
import android.graphics.Typeface;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.View;
import android.view.accessibility.AccessibilityNodeInfo;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import androidx.core.graphics.ColorUtils;

import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.R;
import org.telegram.ui.ActionBar.AlertDialog;
import org.telegram.ui.ActionBar.BaseFragment;
import org.telegram.ui.ActionBar.BottomSheet;
import org.telegram.ui.ActionBar.Theme;

import java.util.Collections;
import java.util.List;
import java.util.function.Consumer;

import app.heartgram.HeartGramPrefs;

public final class QuickAttachmentGrid {
    public static final String KEY = "attachment_grid_actions";
    public static final String DEFAULT_ACTIONS = QuickAttachmentOrder.DEFAULT_ACTIONS;

    private QuickAttachmentGrid() {}

    private static int label(String id) {
        return switch (id) {
            case "gallery" -> R.string.ChatGallery;
            case "camera" -> R.string.Hg4AttachmentCamera;
            case "file" -> R.string.ChatDocument;
            case "music" -> R.string.AttachMusic;
            case "location" -> R.string.ChatLocation;
            case "contact" -> R.string.AttachContact;
            case "poll" -> R.string.Poll;
            default -> R.string.Hg4AllAttachments;
        };
    }

    private static int icon(String id) {
        return switch (id) {
            case "gallery" -> R.drawable.msg_gallery;
            case "camera" -> R.drawable.msg_camera;
            case "file" -> R.drawable.msg_filehq;
            case "music" -> R.drawable.msg_media;
            case "location" -> R.drawable.msg_location;
            case "contact" -> R.drawable.msg_contacts;
            case "poll" -> R.drawable.msg_stats;
            default -> 0;
        };
    }

    private static LinearLayout column(Context context) {
        LinearLayout layout = new LinearLayout(context);
        layout.setOrientation(LinearLayout.VERTICAL);
        return layout;
    }

    private static View tile(Context context, String id, int bg, int fg, View.OnClickListener click) {
        String title = getString(label(id));
        LinearLayout tile = new LinearLayout(context) {
            @Override
            public void onInitializeAccessibilityNodeInfo(AccessibilityNodeInfo info) {
                super.onInitializeAccessibilityNodeInfo(info);
                info.setClassName(android.widget.Button.class.getName());
            }
        };
        tile.setOrientation(LinearLayout.VERTICAL);
        tile.setGravity(Gravity.CENTER);
        tile.setMinimumHeight(dp(68));
        tile.setPadding(dp(4), dp(6), dp(4), dp(6));
        tile.setBackground(Theme.createSimpleSelectorRoundRectDrawable(dp(18), bg,
                ColorUtils.blendARGB(bg, fg, .16f)));
        tile.setContentDescription(title);
        tile.setFocusable(true);
        tile.setOnClickListener(click);

        ImageView image = new ImageView(context);
        image.setImageResource(icon(id));
        image.setColorFilter(fg);
        image.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        tile.addView(image, new LinearLayout.LayoutParams(dp(24), dp(24)));
        TextView text = new TextView(context);
        text.setText(title);
        text.setTextColor(fg);
        text.setTextSize(13);
        text.setGravity(Gravity.CENTER);
        text.setMaxLines(2);
        text.setEllipsize(TextUtils.TruncateAt.END);
        text.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        LinearLayout.LayoutParams label = new LinearLayout.LayoutParams(-1, -2);
        label.topMargin = dp(4);
        tile.addView(text, label);
        return tile;
    }

    /** Null denotes the real Telegram sheet, not a configurable seventh tile. */
    public static boolean show(BaseFragment fragment, Theme.ResourcesProvider resources,
                               List<String> actions, Consumer<String> onAction) {
        Activity activity = fragment.getParentActivity();
        if (activity == null || actions.isEmpty()) return false;
        int sheetColor = Theme.getColor(Theme.key_dialogBackground, resources);
        int bg = ColorUtils.compositeColors(Theme.getColor(Theme.key_chat_attachActiveTab, resources),
                ColorUtils.setAlphaComponent(sheetColor, 255));
        int fg = ColorUtils.setAlphaComponent(Theme.getColor(Theme.key_dialogTextBlack, resources), 255);
        if (ColorUtils.calculateContrast(fg, bg) < 4.5) {
            fg = ColorUtils.calculateContrast(Color.BLACK, bg) >= 4.5 ? Color.BLACK : Color.WHITE;
        }
        int actionColor = Theme.getColor(Theme.key_dialogTextBlue, resources);
        LinearLayout content = column(activity);
        content.setPadding(dp(16), dp(6), dp(16), dp(12));
        ScrollView scroll = new ScrollView(activity);
        scroll.addView(content);
        BottomSheet sheet = new BottomSheet.Builder(activity, false, resources)
                .setTitle(getString(R.string.Hg4QuickAttachments))
                .setCustomView(scroll).create();

        boolean[] chosen = {false};
        String[] result = {null};
        Consumer<String> pick = id -> {
            if (chosen[0]) return;
            chosen[0] = true;
            result[0] = id;
            sheet.dismiss();
        };
        for (int start = 0; start < actions.size(); start += 3) {
            LinearLayout row = new LinearLayout(activity);
            content.addView(row, new LinearLayout.LayoutParams(-1, -2));
            for (int column = 0; column < 3; column++) {
                int i = start + column;
                String id = i < actions.size() ? actions.get(i) : null;
                View view = id == null ? new View(activity) : tile(activity, id, bg, fg, v -> pick.accept(id));
                LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, -1, 1f);
                lp.setMargins(dp(4), dp(4), dp(4), dp(4));
                row.addView(view, lp);
            }
        }
        TextView all = control(activity, getString(R.string.Hg4AllAttachments), actionColor, true);
        all.setOnClickListener(v -> pick.accept(null));
        content.addView(all, new LinearLayout.LayoutParams(-1, -2));
        return fragment.showDialog(sheet, dismissed -> {
            if (chosen[0]) AndroidUtilities.runOnUIThread(() -> {
                if (fragment.getParentActivity() == activity && !activity.isFinishing() && !activity.isDestroyed()
                        && !fragment.isPaused() && fragment.getVisibleDialog() == null) {
                    onAction.accept(result[0]);
                }
            });
        }) != null;
    }

    private static TextView control(Context context, String title, int color, boolean enabled) {
        TextView result = new TextView(context) {
            @Override
            public void onInitializeAccessibilityNodeInfo(AccessibilityNodeInfo info) {
                super.onInitializeAccessibilityNodeInfo(info);
                info.setClassName(android.widget.Button.class.getName());
            }
        };
        result.setText(title);
        result.setTextSize(14);
        result.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
        result.setGravity(Gravity.CENTER);
        result.setMinWidth(dp(48));
        result.setMinimumHeight(dp(48));
        result.setPadding(dp(8), 0, dp(8), 0);
        result.setTextColor(color);
        result.setEnabled(enabled);
        result.setAlpha(enabled ? 1f : .45f);
        result.setFocusable(enabled);
        result.setBackground(Theme.createSimpleSelectorRoundRectDrawable(dp(16), Color.TRANSPARENT,
                ColorUtils.setAlphaComponent(color, 32)));
        return result;
    }

    public static void showSettings(BaseFragment fragment, Runnable onSaved) {
        Activity activity = fragment.getParentActivity();
        if (activity == null) return;
        Theme.ResourcesProvider resources = fragment.getResourceProvider();
        int fg = Theme.getColor(Theme.key_dialogTextBlack, resources);
        int accent = Theme.getColor(Theme.key_dialogTextBlue, resources);
        List<String> order = QuickAttachmentOrder.parse(HeartGramPrefs.prefs().getString(KEY, DEFAULT_ACTIONS));
        LinearLayout items = column(activity);
        items.setPadding(dp(16), 0, dp(16), 0);
        ScrollView scroll = new ScrollView(activity);
        scroll.addView(items);
        Runnable rebuild = new Runnable() {
            @Override
            public void run() {
                items.removeAllViews();
                TextView description = new TextView(activity);
                description.setText(getString(R.string.Hg4QuickAttachmentsHelp));
                description.setTextColor(fg);
                description.setPadding(dp(4), dp(6), dp(4), dp(8));
                items.addView(description);
                for (int i = 0; i < order.size(); i++) {
                    final int index = i;
                    String id = order.get(i);
                    String title = getString(label(id));
                    LinearLayout row = addSettingsRow(activity, items, (i + 1) + ". " + title, fg);
                    addControl(row, "↑", formatString(R.string.Hg4AttachmentMoveUp, title), accent, i > 0,
                            () -> { Collections.swap(order, index, index - 1); run(); });
                    addControl(row, "↓", formatString(R.string.Hg4AttachmentMoveDown, title), accent, i + 1 < order.size(),
                            () -> { Collections.swap(order, index, index + 1); run(); });
                    addControl(row, "−", formatString(R.string.Hg4AttachmentRemove, title), accent, true,
                            () -> { order.remove(index); run(); });
                }
                for (String id : QuickAttachmentOrder.OPTIONS) {
                    if (order.contains(id)) continue;
                    String title = getString(label(id));
                    LinearLayout row = addSettingsRow(activity, items, title, fg);
                    addControl(row, "+", formatString(R.string.Hg4AttachmentAdd, title), accent,
                            order.size() < QuickAttachmentOrder.CAPACITY, () -> { order.add(id); run(); });
                }
            }
        };
        rebuild.run();
        AlertDialog dialog = new AlertDialog.Builder(activity, resources)
                .setTitle(getString(R.string.Hg4QuickAttachments))
                .setView(scroll)
                .setNegativeButton(getString(R.string.Cancel), null)
                .setPositiveButton(getString(R.string.Save), (d, which) -> {
                    HeartGramPrefs.prefs().edit().putString(KEY, TextUtils.join(",", order)).apply();
                    if (onSaved != null) onSaved.run();
                }).create();
        fragment.showDialog(dialog);
    }

    private static LinearLayout addSettingsRow(Context context, LinearLayout items, String title, int fg) {
        LinearLayout row = new LinearLayout(context);
        row.setGravity(Gravity.CENTER_VERTICAL);
        items.addView(row, new LinearLayout.LayoutParams(-1, -2));
        TextView name = new TextView(context);
        name.setText(title);
        name.setTextColor(fg);
        name.setTextSize(16);
        row.addView(name, new LinearLayout.LayoutParams(0, -2, 1f));
        return row;
    }

    private static void addControl(LinearLayout row, String glyph, String description, int accent, boolean enabled, Runnable action) {
        TextView button = control(row.getContext(), glyph, accent, enabled);
        button.setContentDescription(description);
        if (enabled) button.setOnClickListener(v -> action.run());
        row.addView(button, new LinearLayout.LayoutParams(dp(48), -2));
    }
}
