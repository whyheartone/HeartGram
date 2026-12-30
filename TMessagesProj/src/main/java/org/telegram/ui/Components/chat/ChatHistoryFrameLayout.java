package org.telegram.ui.Components.chat;

import android.content.Context;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.Drawable;
import android.net.Uri;

import org.telegram.messenger.NotificationCenter;
import org.telegram.ui.ActionBar.Theme;
import org.telegram.ui.Components.SizeNotifierFrameLayout;

import app.heartgram.settings.ChatAppearance;
import app.heartgram.settings.MessagePalette;
import app.heartgram.settings.VideoWallpaper;
import app.heartgram.settings.WallpaperPoster;

/** Secondary chat screens share the saved cover without starting a second video player. */
public class ChatHistoryFrameLayout extends SizeNotifierFrameLayout implements NotificationCenter.NotificationCenterDelegate {
    private final WallpaperPoster poster = new WallpaperPoster();
    private final ColorDrawable placeholder = new ColorDrawable();
    private ColorDrawable compactBackground;
    private int compactBackgroundColor;
    private Uri video;
    private MessagePalette palette;
    private boolean showingCover;

    public ChatHistoryFrameLayout(Context context) {
        super(context);
    }

    public final void updateChatWallpaper() {
        palette = ChatAppearance.get();
        video = Theme.isCompactMode(null) ? null : VideoWallpaper.saved();
        boolean black = video != null && palette.wallpaperDim() == 100;
        placeholder.setColor(black ? 0xff000000 : Theme.getColor(Theme.key_windowBackgroundGray));
        if (video == null || black) poster.clear();
        setBackgroundImage(getNewDrawable(), getNewDrawableMotion());
        // The tint can change even when setBackgroundImage receives the same drawable.
        invalidateBackground();
    }

    @Override protected Drawable getNewDrawable() {
        if (Theme.isCompactMode(null)) {
            showingCover = false;
            int color = Theme.getColor(Theme.key_chat_compact_background);
            // A crossfade changes the drawable's alpha. Compare the original theme color.
            if (compactBackground == null || compactBackgroundColor != color) {
                compactBackground = new ColorDrawable(color);
                compactBackgroundColor = color;
            }
            return compactBackground;
        }
        // BackgroundView rechecks the drawable on every draw, including after async extraction.
        Drawable cover = null;
        if (video != null) {
            cover = palette.wallpaperDim() == 100 ? placeholder : poster.resolve(
                    backgroundView == null ? this : backgroundView, video, placeholder.getColor());
        }
        showingCover = cover != null;
        if (showingCover) return cover;
        // Avoid waiting on the theme queue. didSetNewWallpapper will refresh a cold cache.
        Drawable wallpaper = super.getNewDrawable();
        return wallpaper != null ? wallpaper : placeholder;
    }

    @Override protected boolean getNewDrawableMotion() {
        return !showingCover && !Theme.isCompactMode(null) && super.getNewDrawableMotion();
    }

    @Override protected boolean isWallpaperFullyDimmed() {
        return showingCover && palette.wallpaperDim() == 100;
    }

    @Override public int wallpaperOverlayColor() {
        if (!showingCover || palette.wallpaperDim() == 0 && palette.wallpaperTint() == 0) return 0;
        return palette.overlay(Theme.getColor(Theme.key_windowBackgroundWhiteBlueText4));
    }

    @Override protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        NotificationCenter center = NotificationCenter.getGlobalInstance();
        center.addObserver(this, NotificationCenter.chatAppearanceChanged);
        center.addObserver(this, NotificationCenter.didSetNewWallpapper);
        updateChatWallpaper();
    }

    @Override protected void onDetachedFromWindow() {
        NotificationCenter center = NotificationCenter.getGlobalInstance();
        center.removeObserver(this, NotificationCenter.chatAppearanceChanged);
        center.removeObserver(this, NotificationCenter.didSetNewWallpapper);
        super.onDetachedFromWindow();
    }

    @Override public void didReceivedNotification(int id, int account, Object... args) {
        updateChatWallpaper();
    }
}
