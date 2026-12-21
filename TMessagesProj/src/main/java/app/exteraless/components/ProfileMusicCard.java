package app.exteraless.components;

import static org.telegram.messenger.AndroidUtilities.dp;
import static org.telegram.messenger.AndroidUtilities.dpf2;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Rect;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.text.TextUtils;
import android.util.TypedValue;
import android.view.Gravity;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.core.graphics.ColorUtils;
import androidx.palette.graphics.Palette;

import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.Emoji;
import org.telegram.messenger.FileLoader;
import org.telegram.messenger.ImageLocation;
import org.telegram.messenger.ImageReceiver;
import org.telegram.messenger.LocaleController;
import org.telegram.messenger.MessageObject;
import org.telegram.messenger.NotificationCenter;
import org.telegram.messenger.R;
import org.telegram.messenger.Utilities;
import org.telegram.messenger.utils.ViewOutlineProviderImpl;
import org.telegram.tgnet.TLRPC;
import org.telegram.ui.ActionBar.Theme;
import org.telegram.ui.Components.AnimatedEmojiDrawable;
import org.telegram.ui.Components.BackupImageView;
import org.telegram.ui.Components.LayoutHelper;
import org.telegram.ui.Components.ProfileMusicView;
import org.telegram.ui.Components.ScaleStateListAnimator;

import app.exteraless.appearance.AppearanceConfig;

public class ProfileMusicCard extends FrameLayout {

    private final Drawable plane;
    private final TextView albumView;
    private int account = -1;
    private TLRPC.Document track;
    private final NotificationCenter.NotificationCenterDelegate loaded = (event, owner, args) -> {
        if (track != null && args.length > 1 && args[1] instanceof java.io.File
                && FileLoader.getAttachFileName(track).equals(args[0])) {
            readMetadata(track, (java.io.File) args[1]);
        }
    };

    private static final float[] PATTERN = {
        -5.5f, 20f, 20f, 0.35f,
        -5.5f, -20f, 20f, 0.35f,
        -36f, -42f, 22f, 0.375f,
        -36f, 0f, 25f, 0.425f,
        -36f, 42f, 22f, 0.375f,
        -70f, 22f, 23f, 0.35f,
        -70f, -22f, 23f, 0.35f,
        -99f, 46f, 21f, 0.275f,
        -99f, 0f, 22f, 0.325f,
        -99f, -46f, 21f, 0.275f,
        -128f, -23f, 20f, 0.225f,
        -128f, 23f, 20f, 0.225f
    };

    private final Theme.ResourcesProvider resourcesProvider;
    private final FrameLayout cardLayout;
    private final BackupImageView imageView;
    private final TextView nameView;
    private final TextView artistView;
    private final AnimatedEmojiDrawable.SwapAnimatedEmojiDrawable emoji;
    private final GradientDrawable background;

    private boolean hasCover;
    private boolean previewOnly;
    private int backgroundColor;
    private int accentColor;
    private long currentEmojiId = -1;
    private long currentDocumentId = -1;
    private long imageToken;
    private long paletteToken = -1;
    private Runnable onCardClick;
    private Runnable onCardLongClick;

    public ProfileMusicCard(Context context, Theme.ResourcesProvider resourcesProvider) {
        super(context);
        this.resourcesProvider = resourcesProvider;
        setPadding(dp(12), 0, dp(12), 0);

        background = new GradientDrawable() {
            @Override
            protected void onBoundsChange(Rect bounds) {
                super.onBoundsChange(bounds);
                setGradientRadius(bounds.width() * 2f);
            }
        };
        background.setDither(true);
        background.setGradientType(GradientDrawable.RADIAL_GRADIENT);
        background.setGradientCenter(1f, 0.5f);
        background.setCornerRadius(dpf2(AppearanceConfig.sectionRadius()));

        plane = context.getDrawable(R.drawable.send_plane_24).mutate();
        cardLayout = new FrameLayout(context) {
            @Override
            protected void dispatchDraw(@NonNull Canvas canvas) {
                if (currentEmojiId > 0) {
                    emoji.setColor(accentColor);
                    drawPattern(canvas, emoji, getWidth(), getHeight(), hasCover ? 1f : 0.4f);
                } else {
                    drawPattern(canvas, plane, getWidth(), getHeight(), 0.3f);
                }
                super.dispatchDraw(canvas);
            }
        };
        cardLayout.setBackground(background);
        cardLayout.setClipToOutline(true);
        cardLayout.setOutlineProvider(ViewOutlineProviderImpl.fromDrawable(background));
        cardLayout.setClickable(true);
        cardLayout.setOnClickListener(v -> {
            if (onCardClick != null) {
                onCardClick.run();
            }
        });
        cardLayout.setOnLongClickListener(v -> {
            if (onCardLongClick == null) {
                return false;
            }
            onCardLongClick.run();
            return true;
        });
        ScaleStateListAnimator.apply(cardLayout, 0.035f, 1.5f);
        addView(cardLayout, LayoutHelper.createFrame(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT));

        emoji = new AnimatedEmojiDrawable.SwapAnimatedEmojiDrawable(cardLayout, false, dp(20), AnimatedEmojiDrawable.CACHE_TYPE_ALERT_PREVIEW_STATIC);

        LinearLayout row = new LinearLayout(context);
        row.setOrientation(LinearLayout.HORIZONTAL);
        cardLayout.addView(row, LayoutHelper.createFrame(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT, Gravity.LEFT | Gravity.TOP, 12, 12, 12, 12));

        imageView = new BackupImageView(context);
        imageView.setClipToOutline(true);
        imageView.setOutlineProvider(ViewOutlineProviderImpl.boundsWithPaddingRoundRect(0, coverCornerRadius()));
        imageView.getImageReceiver().setDelegate(new ImageReceiver.ImageReceiverDelegate() {
            @Override
            public void didSetImage(ImageReceiver imageReceiver, boolean set, boolean thumb, boolean memCache) {
                if (set && !thumb) {
                    extractColors(imageReceiver.getBitmap());
                }
            }
        });
        row.addView(imageView, LayoutHelper.createLinear(68, 68, 0, 0, 12, 0));

        LinearLayout texts = new LinearLayout(context);
        texts.setOrientation(LinearLayout.VERTICAL);
        row.addView(texts, LayoutHelper.createLinear(0, LayoutHelper.WRAP_CONTENT, 1f, Gravity.CENTER_VERTICAL));

        nameView = new TextView(context);
        nameView.setIncludeFontPadding(false);
        nameView.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 16);
        nameView.setTypeface(AndroidUtilities.bold());
        nameView.setSingleLine(true);
        nameView.setEllipsize(TextUtils.TruncateAt.END);
        NotificationCenter.listenEmojiLoading(nameView);
        texts.addView(nameView, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT));

        artistView = new TextView(context);
        artistView.setIncludeFontPadding(false);
        artistView.setTypeface(AndroidUtilities.regular());
        artistView.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 14);
        artistView.setSingleLine(true);
        artistView.setEllipsize(TextUtils.TruncateAt.END);
        artistView.setAlpha(0.6f);
        NotificationCenter.listenEmojiLoading(artistView);
        texts.addView(artistView, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT, 0, 2, 0, 0));

        albumView = new TextView(context);
        albumView.setIncludeFontPadding(false);
        albumView.setTypeface(AndroidUtilities.regular());
        albumView.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 14);
        albumView.setSingleLine(true);
        albumView.setEllipsize(TextUtils.TruncateAt.END);
        albumView.setAlpha(0.6f);
        albumView.setVisibility(GONE);
        texts.addView(albumView, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT));
        applyThemeColors();
    }

    public void setOnCardClickListener(Runnable listener) {
        onCardClick = listener;
    }

    public void setOnCardLongClickListener(Runnable listener) {
        onCardLongClick = listener;
    }

    public void set(TLRPC.Document document, long emojiDocumentId) {
        set(document, emojiDocumentId, org.telegram.messenger.UserConfig.selectedAccount);
    }

    public void set(TLRPC.Document document, long emojiDocumentId, int currentAccount) {
        if (document == null) {
            return;
        }
        CharSequence title = ProfileMusicView.getTitle(document);
        CharSequence author = ProfileMusicView.getAuthor(document);
        if (TextUtils.isEmpty(title)) {
            title = LocaleController.getString(R.string.AudioUnknownTitle);
        }
        if (TextUtils.isEmpty(author)) {
            author = LocaleController.getString(R.string.AudioUnknownArtist);
        }
        nameView.setText(Emoji.replaceEmoji(title, nameView.getPaint().getFontMetricsInt(), false));
        artistView.setText(Emoji.replaceEmoji(author, artistView.getPaint().getFontMetricsInt(), false));

        long emojiId = emojiDocumentId;
        if (emojiId != currentEmojiId) {
            currentEmojiId = emojiId;
            emoji.set(emojiId, true);
            cardLayout.invalidate();
        }

        if (document.id != currentDocumentId || account != currentAccount || ((!hasCover || previewOnly) && paletteToken != imageToken)) {
            if (isAttachedToWindow() && account != currentAccount) {
                if (account >= 0) NotificationCenter.getInstance(account).removeObserver(loaded, NotificationCenter.fileLoaded);
                NotificationCenter.getInstance(currentAccount).addObserver(loaded, NotificationCenter.fileLoaded);
            }
            track = document;
            account = currentAccount;
            imageView.getImageReceiver().setCurrentAccount(account);
            currentDocumentId = document.id;
            applyCover(document);
        }
    }

    private void applyCover(TLRPC.Document document) {
        imageToken++;
        hasCover = false;
        previewOnly = false;
        backgroundColor = 0;
        accentColor = 0;
        albumView.setVisibility(GONE);
        TLRPC.PhotoSize thumb = FileLoader.getClosestPhotoSizeWithSize(document.thumbs, 1000, false, null, true);
        TLRPC.PhotoSize stripped = FileLoader.getStrippedPhotoSize(document.thumbs);
        Drawable placeholder = getContext().getDrawable(R.drawable.nocover_big).mutate();
        placeholder.setTint(getThemedColor(Theme.key_player_button));
        if (stripped != null && stripped.bytes != null) {
            Bitmap preview = org.telegram.messenger.ImageLoader.getStrippedPhotoBitmap(stripped.bytes, "b");
            if (preview != null && preview.getWidth() > 1 && preview.getHeight() > 1) {
                placeholder = new android.graphics.drawable.BitmapDrawable(getResources(), preview);
                int color = AndroidUtilities.getDominantColor(preview);
                backgroundColor = ColorUtils.blendARGB(color, Color.BLACK, 0.6f);
                accentColor = ColorUtils.blendARGB(color, Color.WHITE, 0.3f);
                hasCover = previewOnly = true;
            }
        }
        ImageLocation location = thumb != null ? ImageLocation.getForDocument(thumb, document) : null;
        String artworkUrl = location == null ? MessageObject.getArtworkUrl(document, false) : null;
        if (location != null) {
            imageView.setImage(location, "150_150", placeholder, 0, document);
        } else if (!TextUtils.isEmpty(artworkUrl)) {
            imageView.setImage(ImageLocation.getForPath(artworkUrl), "300_300", placeholder, 0, null);
        } else {
            imageView.setImageDrawable(placeholder);
        }
        applyThemeColors();
        readMetadata(document, null);
    }

    private void readMetadata(TLRPC.Document document, java.io.File downloaded) {
        final long token = imageToken;
        final int owner = account;
        Utilities.globalQueue.postRunnable(() -> {
            FileLoader loader = FileLoader.getInstance(owner);
            java.io.File file = downloaded != null ? downloaded : loader.getPathToAttach(document);
            if (!file.isFile()) file = loader.getPathToAttach(document, true);
            if (!file.isFile()) return;
            org.telegram.messenger.audioinfo.AudioInfo info = org.telegram.messenger.audioinfo.AudioInfo.getAudioInfo(file);
            if (info == null) return;
            Bitmap cover = info.getSmallCover() != null ? info.getSmallCover() : info.getCover();
            String album = info.getAlbum();
            AndroidUtilities.runOnUIThread(() -> {
                if (imageToken != token) return;
                if (!TextUtils.isEmpty(album)) {
                    albumView.setText(album);
                    albumView.setVisibility(VISIBLE);
                }
                if (cover != null && !cover.isRecycled() && (!hasCover || previewOnly) && paletteToken != token) {
                    imageView.setImageBitmap(cover);
                    extractColors(cover);
                }
            });
        });
    }

    private void extractColors(Bitmap bitmap) {
        if (bitmap == null || bitmap.isRecycled() || paletteToken == imageToken) {
            return;
        }
        final long token = imageToken;

        final Bitmap copy;
        try {
            copy = bitmap.copy(Bitmap.Config.ARGB_8888, false);
        } catch (Throwable ignore) {
            return;
        }
        if (copy == null) {
            return;
        }
        paletteToken = token;
        Utilities.globalQueue.postRunnable(() -> {
            int base;
            try {
                Palette palette = Palette.from(copy).generate();
                Palette.Swatch swatch = palette.getDarkVibrantSwatch();
                if (swatch == null) swatch = palette.getMutedSwatch();
                if (swatch == null) swatch = palette.getDarkMutedSwatch();
                if (swatch == null) swatch = palette.getDominantSwatch();
                base = swatch != null ? swatch.getRgb() : AndroidUtilities.getDominantColor(copy);
            } catch (Throwable ignore) {
                AndroidUtilities.runOnUIThread(() -> { if (imageToken == token) paletteToken = -1; });
                return;
            } finally {
                copy.recycle();
            }
            double contrast = ColorUtils.calculateContrast(Color.WHITE, base);
            if (contrast > 15) {
                base = adjustHsl(base, 2f);
            } else if (contrast < 10) {
                base = adjustHsl(base, 0.5f);
            }
            if (ColorUtils.calculateContrast(Color.WHITE, base) < 3) {
                base = ColorUtils.blendARGB(base, Color.BLACK, 0.3f);
            }
            float[] hsl = new float[3];
            ColorUtils.colorToHSL(base, hsl);
            final float luminance;
            if (hsl[2] <= 0.25f) {
                luminance = 2f;
            } else if (hsl[2] <= 0.5f) {
                luminance = 1.5f;
            } else if (hsl[2] <= 0.75f) {
                luminance = 1f;
            } else {
                luminance = 0.5f;
            }
            final int resolved = base;
            final int accent = adjustHsl(base, luminance);
            AndroidUtilities.runOnUIThread(() -> {
                if (token != imageToken) {
                    return;
                }
                hasCover = true;
                previewOnly = false;
                backgroundColor = resolved;
                accentColor = accent;
                applyColors();
            });
        });
    }

    private void applyThemeColors() {
        backgroundColor = hasCover ? backgroundColor : getThemedColor(Theme.key_windowBackgroundWhite);
        accentColor = hasCover ? accentColor : getThemedColor(Theme.key_windowBackgroundWhiteBlackText);
        applyColors();
    }

    private void applyColors() {
        background.mutate();
        background.setColors(new int[]{backgroundColor, hasCover ? adjustHsl(backgroundColor, 1.5f) : backgroundColor});
        int textColor = hasCover ? Color.WHITE : getThemedColor(Theme.key_windowBackgroundWhiteBlackText);
        nameView.setTextColor(textColor);
        artistView.setTextColor(textColor);
        albumView.setTextColor(textColor);
        plane.setTint(textColor);
        cardLayout.invalidate();
    }

    private float coverCornerRadius() {
        return dpf2(Math.max(AppearanceConfig.sectionRadius() - 12, 8));
    }

    private int getThemedColor(int key) {
        return Theme.getColor(key, resourcesProvider);
    }

    private static int adjustHsl(int color, float luminance) {
        float[] hsl = new float[3];
        ColorUtils.colorToHSL(color, hsl);
        hsl[2] = Math.min(hsl[2] * luminance, 1f);
        return ColorUtils.HSLToColor(hsl);
    }

    private static void drawPattern(Canvas canvas, Drawable pattern, float w, float h, float alpha) {
        if (alpha <= 0) {
            return;
        }
        for (int i = 0; i < PATTERN.length; i += 4) {
            final float x = dpf2(PATTERN[i]) + w;
            final float y = dpf2(PATTERN[i + 1]) + h / 2f;
            final float size = dpf2(PATTERN[i + 2]) / 2f;
            pattern.setBounds((int) (x - size), (int) (y - size), (int) (x + size), (int) (y + size));
            pattern.setAlpha((int) (255 * alpha * PATTERN[i + 3]));
            pattern.draw(canvas);
        }
    }

    @Override
    protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        emoji.attach();
        if (account >= 0) NotificationCenter.getInstance(account).addObserver(loaded, NotificationCenter.fileLoaded);
    }

    @Override
    protected void onDetachedFromWindow() {
        super.onDetachedFromWindow();
        emoji.detach();
        if (account >= 0) NotificationCenter.getInstance(account).removeObserver(loaded, NotificationCenter.fileLoaded);
    }
}
