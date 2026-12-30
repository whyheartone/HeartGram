package app.heartgram.badges;

import static org.telegram.messenger.AndroidUtilities.dp;

import android.app.Activity;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.PorterDuff;
import android.graphics.PorterDuffColorFilter;
import android.os.Build;
import android.text.Editable;
import android.text.InputFilter;
import android.text.InputType;
import android.text.TextUtils;
import android.text.TextWatcher;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import org.json.JSONObject;
import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.LocaleController;
import org.telegram.messenger.R;
import org.telegram.messenger.UserConfig;
import org.telegram.tgnet.TLRPC;
import org.telegram.tgnet.tl.TL_stars;
import org.telegram.tlgen.*;
import org.telegram.ui.ActionBar.AlertDialog;
import org.telegram.ui.ActionBar.BaseFragment;
import org.telegram.ui.ActionBar.BottomSheet;
import org.telegram.ui.ActionBar.Theme;
import org.telegram.ui.Components.AnimatedEmojiDrawable;
import org.telegram.ui.Components.BulletinFactory;
import org.telegram.ui.Components.EmojiTextView;
import org.telegram.ui.Components.LayoutHelper;
import org.telegram.ui.SelectAnimatedEmojiDialog;

import java.lang.ref.WeakReference;
import java.util.function.Consumer;

import app.heartgram.HapticScrollView;
import app.heartgram.Haptics;

/**
 * Редактор своего значка: эмодзи из пикера Telegram, подпись с форматированием, «Сохранить» и «Сбросить».
 * Права и вход проверяет HeartGram API; правка видна в кабинете и у всех, кто нажмёт на значок.
 */
public final class HeartGramEditor {

    /** Один повторный вход после 401, чтобы не зациклиться. */
    private boolean retried;
    private final HeartGramApi api;
    private final WeakReference<BaseFragment> owner;

    private HeartGramEditor(BaseFragment fragment, Activity activity) {
        owner = new WeakReference<>(fragment);
        api = new HeartGramApi(activity, fragment.getCurrentAccount());
    }

    private void ui(Consumer<BaseFragment> action) {
        AndroidUtilities.runOnUIThread(() -> {
            BaseFragment fragment = owner.get();
            if (fragment == null || fragment.isRemovingFromStack()
                    || fragment.getCurrentAccount() != api.account || !api.isCurrent()) return;
            Activity activity = fragment.getParentActivity();
            if (activity == null || activity.isFinishing() || activity.isDestroyed()) return;
            action.accept(fragment);
        });
    }

    private static String tr(String ru, String en) {
        return "ru".equals(LocaleController.getInstance().getCurrentLocale().getLanguage()) ? ru : en;
    }

    private void toast(final String text) {
        ui(f -> Toast.makeText(f.getParentActivity(), text, Toast.LENGTH_LONG).show());
    }

    // ── вход ────────────────────────────────────────────────────────────────────

    public static void open(final BaseFragment fragment) {
        android.util.Log.d("HeartGramEditor", "open, configured=" + HeartGramApi.configured());
        final Activity activity = fragment == null ? null : fragment.getParentActivity();
        if (activity == null) {
            return;
        }
        new HeartGramEditor(fragment, activity).start(fragment);
    }

    private void start(BaseFragment fragment) {
        if (!api.isCurrent()) return;
        if (!HeartGramApi.configured()) {
            toast(tr("Редактор значка недоступен в этой сборке", "Badge editor is not available in this build"));
            return;
        }
        final String token = api.token();
        if (token != null) {
            load(fragment, token);
        } else {
            authenticate(fragment);
        }
    }

    private void authenticate(final BaseFragment fragment) {
        final Activity activity = fragment.getParentActivity();
        final JSONObject device = new JSONObject();
        try {
            device.put("id", String.valueOf(api.userId));
            device.put("hwid", HeartGramApi.hwid(activity));
            device.put("label", Build.MODEL);
        } catch (Throwable ignored) {
        }
        api.read("/api/ext/auth/config", null, cfg -> {
            JSONObject config = cfg.json();
            boolean botDisabled = cfg.code == 503 && "not_configured".equals(config.optString("error"));
            if (!cfg.ok() && !botDisabled && cfg.code != 404) {
                signInFailure(cfg);
                return;
            }
            String data = cfg.ok() ? api.initData(config) : null;
            if (!api.isCurrent()) return;
            if (!TextUtils.isEmpty(data)) {
                JSONObject web = new JSONObject();
                try {
                    web.put("initData", data);
                } catch (org.json.JSONException invalid) {
                    signInFailure(cfg);
                    return;
                }
                HeartGramApi.Response result = api.call("POST", "/api/ext/auth/webapp", null, web);
                // Device binding is a fallback for unavailable Telegram sign-in only.
                if (result.code != 401 && result.code != 404
                        && !(result.code == 503 && "not_configured".equals(result.json().optString("error")))) {
                    finishSignIn(result, null);
                    return;
                }
            }
            finishSignIn(api.call("POST", "/api/ext/auth/device", null, device), device);
        });
    }

    private void finishSignIn(HeartGramApi.Response result, JSONObject device) {
        if (!api.isCurrent()) return;
        String token = result.token();
        if (!token.isEmpty()) {
            api.saveToken(token);
            ui(f -> load(f, token));
            return;
        }
        String error = result.json().optString("error");
        if (result.code == 403 && "not_bound".equals(error)) {
            if (device != null) ui(f -> codeDialog(f, device));
            else toast(tr("Код не подошёл или устарел", "The code is wrong or expired"));
        } else if (result.code == 403 && "device_limit".equals(error)) {
            toast(tr("Уже привязано 3 устройства", "Already 3 devices linked"));
        } else if (result.code == 403 && "invalid_key".equals(error)) {
            toast(tr("Ключ не подошёл", "The key was rejected"));
        } else if (result.code == 403 && "forbidden".equals(error)) {
            toast(tr("Правка значка вам недоступна", "Badge editing is not available to you"));
        } else if (device != null && (result.code == 404 || result.code == 405)) {
            // Older servers support the admin key but have no device endpoint.
            ui(f -> BulletinFactory.of(f).createSimpleBulletin(R.raw.chats_infotip,
                    tr("Автовход недоступен", "Automatic sign-in unavailable"),
                    tr("Ввести ключ", "Enter key"), () -> ui(this::keyDialog)).show());
        } else {
            signInFailure(result);
        }
    }

    private void signInFailure(HeartGramApi.Response result) {
        if (result.code == 429) {
            ui(f -> BulletinFactory.of(f).createErrorBulletin(tr("Слишком много попыток. Попробуйте позже.",
                    "Too many attempts. Try again later.")).show());
            return;
        }
        String message = result.code <= 0 ? connectionError()
                : tr("Не удалось открыть редактор", "Could not open the editor");
        ui(f -> BulletinFactory.of(f).createSimpleBulletin(R.raw.chats_infotip, message,
                tr("Повторить", "Retry"), () -> ui(this::start)).show());
    }

    private static String connectionError() {
        return tr("Нет связи с HeartGram", "Could not reach HeartGram");
    }

    private static EditText codeField(Context context, String hint) {
        EditText field = new EditText(context);
        field.setTypeface(org.telegram.messenger.AndroidUtilities.regular());
        field.setHint(hint);
        field.setSingleLine(true);
        field.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_CAP_CHARACTERS | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
        field.setTextColor(Theme.getColor(Theme.key_dialogTextBlack));
        field.setHintTextColor(Theme.getColor(Theme.key_dialogTextGray2));
        return field;
    }

    private void codeDialog(final BaseFragment fragment, final JSONObject device) {
        final Activity activity = fragment.getParentActivity();
        if (activity == null) {
            return;
        }
        LinearLayout box = new LinearLayout(activity);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(dp(24), dp(8), dp(24), 0);
        final EditText code = codeField(activity, tr("Код привязки", "Link code"));
        box.addView(code);
        new AlertDialog.Builder(activity)
                .setTitle(tr("Привязка телефона", "Link this phone"))
                .setMessage(tr("Введите код из редактора значка на привязанном телефоне или обратитесь к администратору HeartGram.",
                        "Enter the code from the badge editor on a linked phone or contact a HeartGram admin."))
                .setNeutralButton(tr("По ключу", "Use key"), (d, w) -> ui(this::keyDialog))
                .setView(box)
                .setNegativeButton(tr("Отмена", "Cancel"), null)
                .setPositiveButton(tr("Привязать", "Link"), (d, w) -> {
                    JSONObject body = new JSONObject();
                    try {
                        body.put("id", device.optString("id"));
                        body.put("hwid", device.optString("hwid"));
                        body.put("label", device.optString("label"));
                        body.put("code", code.getText().toString().trim());
                    } catch (Throwable ignored) {
                    }
                    HeartGramApi.io.execute(() -> finishSignIn(
                            api.call("POST", "/api/ext/auth/device", null, body), null));
                })
                .show();
    }

    private void keyDialog(final BaseFragment fragment) {
        final Activity activity = fragment.getParentActivity();
        if (activity == null) {
            return;
        }
        LinearLayout box = new LinearLayout(activity);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(dp(24), dp(8), dp(24), 0);
        final EditText key = codeField(activity, tr("Введите ключ", "Enter key"));
        box.addView(key);
        new AlertDialog.Builder(activity)
                .setTitle(tr("Ключ правки", "Edit key"))
                .setMessage(tr("Ключ выдаёт админ HeartGram. Вход запоминается на 30 дней.",
                        "The key is issued by a HeartGram admin. Enter it once, the login is remembered for 30 days."))
                .setView(box)
                .setNegativeButton(tr("Отмена", "Cancel"), null)
                .setPositiveButton(tr("Войти", "Sign in"), (d, w) -> {
                    final String k = key.getText().toString().trim();
                    if (k.isEmpty()) {
                        return;
                    }
                    JSONObject body = new JSONObject();
                    try {
                        body.put("id", String.valueOf(api.userId));
                        body.put("key", k);
                    } catch (Throwable ignored) {
                    }
                    HeartGramApi.io.execute(() -> finishSignIn(
                            api.call("POST", "/api/ext/auth/code", null, body), null));
                })
                .show();
    }

    // ── данные и окно ───────────────────────────────────────────────────────────

    private void load(final BaseFragment fragment, final String token) {
        final Activity activity = fragment.getParentActivity();
        if (activity == null) {
            return;
        }
        api.read("/api/ext/self", token, r -> {
            if (!token.equals(api.token())) return;
            if (r.code == 401 && !retried) {
                retried = true;
                api.clearToken(token);
                ui(this::authenticate);
                return;
            }
            retried = false;
            if (r.code == 403) {
                toast(tr("Правка значка вам пока недоступна", "Badge editing is not available to you yet"));
                return;
            }
            final JSONObject self = r.json();
            if (!r.ok() || !String.valueOf(api.userId).equals(self.optString("id"))) {
                signInFailure(r);
                return;
            }
            ui(f -> showSheet(f, token, self));
        });
    }

    private void showSheet(final BaseFragment fragment, final String token, JSONObject self) {
        final Activity activity = fragment.getParentActivity();
        if (activity == null) {
            return;
        }
        JSONObject edit = self.optJSONObject("edit");
        JSONObject def = self.optJSONObject("default");
        JSONObject limits = self.optJSONObject("limits");
        final int captionMax = limits == null ? 200 : Math.max(1, limits.optInt("captionMax", 200));
        String caption = HeartGramMarkup.readCaption(edit);
        final String defaultCaption = HeartGramMarkup.readCaption(def);
        final long me = api.userId;
        final long defaultDocument = HeartGramBadges.defaultDocument(me);
        String emojiRef = edit != null ? edit.optString("emoji") : "";
        long start = HeartGramBadges.numericDocument(emojiRef);
        if (start == 0) start = HeartGramBadges.documentFor(UserConfig.getInstance(api.account).getCurrentUser());
        final long original = start != 0 ? start : defaultDocument;
        final TLGen_User user = UserConfig.getInstance(api.account).getCurrentUser();
        final HeartGramBadges.Info info = HeartGramBadges.infoFor(user);
        Theme.ResourcesProvider colors = fragment.getResourceProvider();
        final int ink = Theme.getColor(Theme.key_dialogTextBlack, colors);
        final int muted = Theme.getColor(Theme.key_dialogTextGray2, colors);
        final int surface = Theme.getColor(Theme.key_windowBackgroundGray, colors);
        final int accent = Theme.getColor(Theme.key_featuredStickers_addButton, colors);
        final int onAccent = Theme.getColor(Theme.key_featuredStickers_buttonText, colors);
        final BottomSheet sheet = new BottomSheet(activity, true, colors);
        sheet.setCanDismissWithSwipe(false);

        LinearLayout root = column(activity);
        root.setPadding(dp(16), 0, dp(16), dp(12));
        root.setFocusableInTouchMode(true);
        root.requestFocus();
        LinearLayout editor = column(activity);
        HapticScrollView scroll = new HapticScrollView(activity) {
            private int previousBottom;

            @Override protected void onLayout(boolean changed, int left, int top, int right, int bottom) {
                super.onLayout(changed, left, top, right, bottom);
                // Keep formatting controls with the field as the keyboard and preview resize.
                // Do not pin the scroll position while the user is browsing the preview.
                if (editor.hasFocus() && (changed || previousBottom != editor.getBottom())
                        && editor.getHeight() <= getHeight()) {
                    int hidden = editor.getBottom() - getScrollY() - getHeight();
                    if (hidden > 0) scrollBy(0, hidden);
                }
                previousBottom = editor.getBottom();
            }
        };
        scroll.setVerticalScrollBarEnabled(false);
        LinearLayout body = column(activity);
        scroll.addView(body);
        root.addView(scroll, new LinearLayout.LayoutParams(-1, -2, 1f));

        LinearLayout heading = row(body);
        heading.addView(label(activity, tr("Мой значок", "My badge"), 20, ink, true), weight());
        if (info != null && info.number > 0) {
            TextView number = label(activity, "#" + info.number,
                    13, accent, true);
            number.setContentDescription(LocaleController.formatString(R.string.HGBadgeNumber, info.number));
            number.setPadding(dp(10), dp(5), dp(10), dp(5));
            number.setBackground(Theme.createRoundRectDrawable(dp(16), surface));
            heading.addView(number, -2, -2);
        }

        // The entire preview opens the Telegram picker, including the space around the art.
        LinearLayout card = column(activity);
        card.setGravity(Gravity.CENTER_HORIZONTAL);
        card.setBackground(selector(surface, 22));
        card.setPadding(dp(12), dp(4), dp(12), dp(10));
        body.addView(card, -1, -2);
        FrameLayout art = new FrameLayout(activity);
        art.addView(HeartGramBadgeSheet.createStarsView(activity, accent, 35, 101),
                new FrameLayout.LayoutParams(-1, -1));
        Emoji preview = new Emoji(activity, api.account, original, accent);
        art.addView(preview, new FrameLayout.LayoutParams(dp(72), dp(72), Gravity.CENTER));
        ImageView pencil = icon(activity, R.drawable.msg_edit, onAccent);
        pencil.setPadding(dp(5), dp(5), dp(5), dp(5));
        pencil.setBackground(Theme.createRoundRectDrawable(dp(13), accent));
        pencil.setTranslationX(dp(29));
        pencil.setTranslationY(dp(26));
        art.addView(pencil, new FrameLayout.LayoutParams(dp(26), dp(26), Gravity.CENTER));
        card.addView(art, -1, dp(94));

        TextView rendered = label(activity, "", 14, ink, false);
        org.telegram.messenger.NotificationCenter.listenEmojiLoading(rendered);
        rendered.setLinkTextColor(Theme.getColor(Theme.key_windowBackgroundWhiteLinkText, colors));
        rendered.setGravity(Gravity.CENTER);
        rendered.setPadding(dp(6), dp(6), dp(6), dp(2));
        card.addView(rendered, -1, -2);
        pencil.setContentDescription(tr("Выбрать эмодзи", "Choose emoji"));

        LinearLayout captionRow = row(body);
        captionRow.addView(label(activity, tr("Подпись", "Caption"), 15, ink, true), weight());
        TextView counter = label(activity, "", 13, muted, false);
        counter.setTextDirection(View.TEXT_DIRECTION_LTR);
        captionRow.addView(counter, -2, -2);

        editor.setBackground(Theme.createRoundRectDrawable(dp(18), surface));
        body.addView(editor, -1, -2);
        final EditText field = new EditText(activity);
        field.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_MULTI_LINE | InputType.TYPE_TEXT_FLAG_CAP_SENTENCES);
        field.setSingleLine(false);
        field.setImeOptions(android.view.inputmethod.EditorInfo.IME_FLAG_NO_ENTER_ACTION);
        field.setTypeface(AndroidUtilities.regular());
        field.setTextColor(ink);
        field.setHintTextColor(muted);
        field.setHint(tr("Без подписи — текст уровня значка", "Leave blank to show the badge tier text"));
        field.setTextSize(TypedValue.COMPLEX_UNIT_SP, 16);
        field.setIncludeFontPadding(false);
        field.setMinLines(2);
        field.setMaxLines(5);
        field.setGravity(Gravity.TOP | Gravity.START);
        field.setBackground(null);
        field.setPadding(dp(14), dp(12), dp(14), dp(6));
        field.setText(caption);
        field.setFilters(new InputFilter[]{new InputFilter.LengthFilter(captionMax)});
        editor.addView(field, -1, -2);

        LinearLayout tools = row(editor);
        TextView bold = label(activity, tr("Ж", "B"), 18, ink, true);
        bold.setGravity(Gravity.CENTER);
        tool(tools, bold, tr("Жирный", "Bold"), v -> wrap(field, "**", "**"));
        tool(tools, icon(activity, R.drawable.msg_link_1, ink), tr("Ссылка", "Link"), v -> linkDialog(activity, field));
        tool(tools, icon(activity, R.drawable.msg_mention, ink), tr("Упоминание", "Mention"), v -> insert(field, "@"));
        TextView hint = label(activity, tr("Подпись видна всем, кто откроет значок. До 3 ссылок.",
                "Anyone who opens your badge can see the caption. Up to 3 links."), 13, muted, false);
        hint.setPadding(dp(4), dp(8), dp(4), dp(4));
        body.addView(hint, -1, -2);

        LinearLayout actions = row(root);
        actions.setPadding(0, dp(10), 0, 0);
        String resetText = tr("Сбросить", "Reset");
        TextView reset = button(activity, resetText, accent, surface);
        TextView save = button(activity, tr("Сохранить", "Save"), onAccent, accent);
        actions.addView(reset, weight());
        LinearLayout.LayoutParams primary = weight();
        primary.setMarginStart(dp(10));
        actions.addView(save, primary);

        // Reset only stages the defaults. The single network write occurs on Save.
        class Draft implements TextWatcher {
            long document = original, previousDocument;
            String previousText;
            boolean working;
            String confirmation;
            void bind() {
                String raw = field.getText().toString();
                String value = HeartGramMarkup.decodeCaption(raw).trim();
                String sample = value.isEmpty() ? defaultCaption : value;
                if (info != null) sample = HeartGramBadges.substitute(sample, user, info);
                CharSequence display = TextUtils.isEmpty(sample) && info != null
                        ? HeartGramBadgeSheet.title(info) : HeartGramMarkup.render(activity, sample);
                rendered.setVisibility(TextUtils.isEmpty(display) ? View.GONE : View.VISIBLE);
                rendered.setText(display);
                HeartGramBadgeSheet.preloadCaptionEmoji(rendered);
                counter.setText(raw.length() + " / " + captionMax);
                counter.setTextColor(raw.length() > captionMax ? Theme.getColor(Theme.key_text_RedRegular, colors) : muted);
                boolean changed = document != original || !value.equals(caption.trim());
                enabled(save, !working && changed && raw.length() <= captionMax);
                enabled(reset, !working && (previousText != null || !raw.isEmpty() || document != defaultDocument));
                reset.setText(previousText == null ? resetText : tr("Отменить", "Undo"));
            }
            void select(long id) {
                document = id;
                preview.set(id);
                bind();
            }
            void resetOrUndo() {
                if (previousText == null) {
                    String backup = field.getText().toString();
                    previousDocument = document;
                    field.setText("");
                    previousText = backup;
                    select(defaultDocument);
                } else {
                    String backup = previousText;
                    previousText = null;
                    // A reduced server limit must not truncate an older caption on Undo.
                    InputFilter[] filters = field.getFilters();
                    field.setFilters(new InputFilter[0]);
                    try {
                        field.setText(backup);
                    } finally {
                        field.setFilters(filters);
                    }
                    select(previousDocument);
                }
                field.setSelection(field.length());
            }
            void busy(boolean saving) {
                working = saving;
                field.setEnabled(!saving);
                card.setEnabled(!saving);
                for (int i = 0; i < tools.getChildCount(); i++) tools.getChildAt(i).setEnabled(!saving);
                save.setText(saving ? tr("Сохраняем…", "Saving…") : tr("Сохранить", "Save"));
                bind();
            }
            @Override public void beforeTextChanged(CharSequence s, int start, int count, int after) {}
            @Override public void onTextChanged(CharSequence s, int start, int before, int count) {}
            @Override public void afterTextChanged(Editable s) {
                previousText = null;
                bind();
            }
        }
        Draft draft = new Draft();
        field.addTextChangedListener(draft);
        draft.bind();
        card.setOnClickListener(v -> {
            Haptics.tap(v, Haptics.Action.PICKER);
            AndroidUtilities.hideKeyboard(field);
            field.clearFocus();
            pickEmoji(fragment, art, draft.document, doc -> {
                if (!sheet.isShowing() || draft.working) return;
                draft.previousText = null;
                draft.select(doc == 0 ? defaultDocument : doc);
            });
        });
        reset.setOnClickListener(v -> draft.resetOrUndo());
        save.setOnClickListener(v -> {
            if (draft.working || !api.isCurrent()) return;
            String text = HeartGramMarkup.decodeCaption(field.getText().toString()).trim();
            boolean clear = text.isEmpty() && draft.document == defaultDocument;
            JSONObject payload = new JSONObject();
            try {
                payload.put("caption", HeartGramMarkup.encodeCaption(text));
                payload.put("emoji", draft.document == defaultDocument ? "" : String.valueOf(draft.document));
            } catch (org.json.JSONException invalid) {
                return;
            }
            draft.busy(true);
            AndroidUtilities.hideKeyboard(field);
            HeartGramApi.io.execute(() -> {
                HeartGramApi.Response result = api.call(clear ? "DELETE" : "PUT", "/api/ext/self", token, clear ? null : payload);
                if (result.ok()) HeartGramBadges.refreshNow();
                if (result.code == 401) api.clearToken(token);
                ui(f -> {
                    boolean open = sheet.isShowing() && !sheet.isDismissed();
                    if (result.ok()) {
                        String message = clear ? tr("Значок сброшен", "Badge reset") : tr("Значок сохранён", "Badge saved");
                        if (open) {
                            draft.confirmation = message;
                            sheet.dismiss();
                        } else {
                            BulletinFactory.of(f).createSuccessBulletin(message).show();
                        }
                    } else {
                        String error = result.code <= 0 ? connectionError() : result.code == 401
                                ? tr("Вход устарел, откройте редактор снова", "Session expired, open the editor again")
                                : tr("Не удалось сохранить", "Could not save") + " (" + result.code + ")";
                        if (open) draft.busy(false);
                        BulletinFactory factory = open ? BulletinFactory.of(sheet.getContainer(), colors) : BulletinFactory.of(f);
                        factory.createErrorBulletin(error).show();
                    }
                });
            });
        });
        sheet.setCustomView(root);
        fragment.showDialog(sheet, dialog -> {
            if (draft.confirmation != null) {
                ui(f -> BulletinFactory.of(f).createSuccessBulletin(draft.confirmation).show());
            }
        });
    }

    private void issueCode(final Activity activity, final String token) {
        HeartGramApi.io.execute(() -> {
            HeartGramApi.Response r = api.call("POST", "/api/ext/device/link", token, null);
            final String code = r.json().optString("code");
            if (!r.ok() || code.isEmpty()) {
                toast(r.code <= 0 ? connectionError() : tr("Не удалось получить код", "Could not get a code") + " (" + r.code + ")");
                return;
            }
            ui(f -> new AlertDialog.Builder(f.getParentActivity())
                    .setTitle(tr("Код для нового телефона", "Code for a new phone"))
                    .setMessage(code + "\n\n" + tr("Введите на новом телефоне в течение 5 минут. Код одноразовый.",
                            "Enter it on the new phone within 5 minutes. The code works once."))
                    .setPositiveButton("OK", null)
                    .show());
        });
    }

    // ── пикер эмодзи ────────────────────────────────────────────────────────────

    private interface DocumentCallback {
        void onSelected(long documentId);
    }

    private static void pickEmoji(final BaseFragment fragment, final View anchor, long current, final DocumentCallback callback) {
        final SelectAnimatedEmojiDialog.SelectAnimatedEmojiDialogWindow[] popup = new SelectAnimatedEmojiDialog.SelectAnimatedEmojiDialogWindow[1];
        SelectAnimatedEmojiDialog dialog = new SelectAnimatedEmojiDialog(fragment, anchor.getContext(), true, null,
                SelectAnimatedEmojiDialog.TYPE_EMOJI_STATUS, true, fragment.getResourceProvider(), 24,
                Theme.getColor(Theme.key_featuredStickers_addButton)) {
            @Override
            protected void onEmojiSelected(View emojiView, Long documentId, TLRPC.Document document, TL_stars.TL_starGiftUnique gift, Integer until) {
                callback.onSelected(documentId == null ? 0 : documentId);
                if (popup[0] != null) {
                    popup[0].dismiss();
                }
            }

            @Override
            protected float getScrimDrawableTranslationY() {
                return 0;
            }
        };
        dialog.setSelected(current == 0 ? null : current);
        dialog.setSaveState(3);
        popup[0] = new SelectAnimatedEmojiDialog.SelectAnimatedEmojiDialogWindow(dialog, LayoutHelper.WRAP_CONTENT, LayoutHelper.WRAP_CONTENT);
        popup[0].showAsDropDown(anchor, 0, -dp(40), Gravity.CENTER_HORIZONTAL);
        popup[0].dimBehind();
    }

    // ── разметка подписи ────────────────────────────────────────────────────────

    private static void wrap(EditText e, String left, String right) {
        int a = Math.max(0, Math.min(e.getSelectionStart(), e.getSelectionEnd()));
        int b = Math.max(0, Math.max(e.getSelectionStart(), e.getSelectionEnd()));
        Editable text = e.getText();
        String replacement = left + text.subSequence(a, b) + right;
        if (!fits(e, b - a, replacement.length())) return;
        text.replace(a, b, replacement);
        e.setSelection(a + left.length(), b + left.length());
    }

    private static void insert(EditText e, String s) {
        int a = Math.max(0, Math.min(e.getSelectionStart(), e.getSelectionEnd()));
        int b = Math.max(0, Math.max(e.getSelectionStart(), e.getSelectionEnd()));
        if (fits(e, b - a, s.length())) e.getText().replace(a, b, s);
    }

    // LengthFilter otherwise truncates markup and can leave the cursor beyond the text.
    private static boolean fits(EditText field, int removed, int added) {
        for (InputFilter filter : field.getFilters()) {
            if (filter instanceof InputFilter.LengthFilter limit && field.length() - removed + added > limit.getMax()) {
                Toast.makeText(field.getContext(), tr("Недостаточно места в подписи", "Caption is too long"), Toast.LENGTH_SHORT).show();
                return false;
            }
        }
        return true;
    }

    private static void linkDialog(final Activity activity, final EditText caption) {
        LinearLayout box = new LinearLayout(activity);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(dp(24), dp(8), dp(24), 0);
        final EditText url = codeField(activity, "https://…");
        url.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_URI);
        box.addView(url);
        new AlertDialog.Builder(activity)
                .setTitle(tr("Ссылка", "Link"))
                .setView(box)
                .setNegativeButton(tr("Отмена", "Cancel"), null)
                .setPositiveButton("OK", (d, w) -> {
                    String link = url.getText().toString().trim();
                    if (link.isEmpty()) {
                        return;
                    }
                    int a = Math.max(0, Math.min(caption.getSelectionStart(), caption.getSelectionEnd()));
                    int b = Math.max(0, Math.max(caption.getSelectionStart(), caption.getSelectionEnd()));
                    String selected = a == b ? tr("ссылка", "link") : caption.getText().subSequence(a, b).toString();
                    insert(caption, "[" + selected + "](" + link + ")");
                })
                .show();
    }

    // ── мелкие виджеты ──────────────────────────────────────────────────────────

    private static LinearLayout column(Context context) {
        LinearLayout layout = new LinearLayout(context);
        layout.setOrientation(LinearLayout.VERTICAL);
        return layout;
    }

    private static LinearLayout row(LinearLayout parent) {
        LinearLayout row = new LinearLayout(parent.getContext());
        row.setMinimumHeight(dp(48));
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setBaselineAligned(false);
        parent.addView(row, -1, -2);
        return row;
    }

    private static LinearLayout.LayoutParams weight() {
        return new LinearLayout.LayoutParams(0, -2, 1f);
    }

    private static TextView label(Context context, CharSequence text, int sp, int color, boolean bold) {
        TextView tv = new EmojiTextView(context);
        tv.setTypeface(bold ? AndroidUtilities.bold() : AndroidUtilities.regular());
        tv.setIncludeFontPadding(false);
        tv.setTextSize(TypedValue.COMPLEX_UNIT_SP, sp);
        tv.setTextColor(color);
        tv.setText(text);
        return tv;
    }

    private static ImageView icon(Context context, int resource, int color) {
        ImageView icon = new ImageView(context);
        icon.setImageResource(resource);
        icon.setScaleType(ImageView.ScaleType.FIT_CENTER);
        icon.setColorFilter(color, PorterDuff.Mode.SRC_IN);
        icon.setPadding(dp(13), dp(13), dp(13), dp(13));
        return icon;
    }

    private static android.graphics.drawable.Drawable selector(int surface, int radius) {
        return Theme.createSimpleSelectorRoundRectDrawable(dp(radius), surface,
                Theme.blendOver(surface, androidx.core.graphics.ColorUtils.calculateLuminance(surface) > .5 ? 0x19000000 : 0x20ffffff));
    }

    private static void tool(LinearLayout tools, View button, String description, View.OnClickListener click) {
        button.setContentDescription(description);
        button.setBackground(Theme.createSimpleSelectorRoundRectDrawable(dp(16), 0,
                Theme.getColor(Theme.key_listSelector)));
        button.setMinimumHeight(dp(48));
        button.setOnClickListener(click);
        tools.addView(button, new LinearLayout.LayoutParams(0, dp(48), 1f));
    }

    private static TextView button(Context context, String text, int ink, int surface) {
        TextView tv = label(context, text, 16, ink, true);
        tv.setGravity(Gravity.CENTER);
        tv.setPadding(dp(6), dp(9), dp(6), dp(9));
        tv.setMinimumHeight(dp(48));
        tv.setBackground(selector(surface, 24));
        return tv;
    }

    private static void enabled(View view, boolean enabled) {
        view.setEnabled(enabled);
        view.setAlpha(enabled ? 1f : .45f);
    }

    private static final class Emoji extends View {
        private AnimatedEmojiDrawable drawable;
        private final PorterDuffColorFilter tint;
        private final int account;

        Emoji(Context context, int account, long documentId, int accent) {
            super(context);
            this.account = account;
            tint = new PorterDuffColorFilter(accent, PorterDuff.Mode.SRC_IN);
            set(documentId);
        }

        void set(long documentId) {
            if (drawable != null && isAttachedToWindow()) drawable.removeView(this);
            drawable = documentId == 0 ? null : AnimatedEmojiDrawable.make(account,
                    AnimatedEmojiDrawable.CACHE_TYPE_ALERT_PREVIEW_LARGE_140, documentId);
            if (drawable == null) {
                android.graphics.drawable.Drawable heart = getContext().getDrawable(R.drawable.msg_reactions2).mutate();
                heart.setColorFilter(tint);
                setBackground(heart);
            } else {
                setBackground(null);
                if (isAttachedToWindow()) drawable.addView(this);
            }
            invalidate();
        }

        @Override protected void onAttachedToWindow() {
            super.onAttachedToWindow();
            if (drawable != null) drawable.addView(this);
        }

        @Override protected void onDetachedFromWindow() {
            if (drawable != null) drawable.removeView(this);
            super.onDetachedFromWindow();
        }

        @Override protected void onDraw(Canvas canvas) {
            if (drawable == null) return;
            drawable.setBounds(0, 0, getWidth(), getHeight());
            boolean colorable = drawable.canOverrideColor();
            if (colorable) drawable.setColorFilter(tint);
            drawable.draw(canvas);
            if (colorable) drawable.setColorFilter(null);
        }
    }
}
