package com.exteragram.messenger.player.ui;

import static org.telegram.messenger.AndroidUtilities.dp;
import static org.telegram.messenger.AndroidUtilities.dpf2;
import static org.telegram.messenger.LocaleController.getString;

import android.annotation.SuppressLint;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.LinearGradient;
import android.graphics.Matrix;
import android.graphics.Outline;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.graphics.Shader;
import android.os.SystemClock;
import android.text.TextPaint;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.View;
import android.view.ViewOutlineProvider;
import android.widget.FrameLayout;

import androidx.annotation.NonNull;
import androidx.core.graphics.ColorUtils;

import com.exteragram.messenger.ExteraConfig;
import com.exteragram.messenger.player.CoverColorExtractor;
import com.exteragram.messenger.player.PlayerColors;
import com.exteragram.messenger.player.PlayerCovers;
import com.exteragram.messenger.player.TrackQuery;
import com.exteragram.messenger.player.lyrics.Lyrics;
import com.exteragram.messenger.player.lyrics.LyricsProvider;
import com.exteragram.messenger.player.lyrics.LyricsRepository;
import com.exteragram.messenger.player.mini.MiniPlayerUiHelper;

import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.ImageReceiver;
import org.telegram.messenger.MediaController;
import org.telegram.messenger.MessageObject;
import org.telegram.messenger.NotificationCenter;
import org.telegram.messenger.R;
import org.telegram.messenger.UserConfig;
import org.telegram.messenger.Utilities;
import org.telegram.ui.ActionBar.Theme;
import org.telegram.ui.Components.LayoutHelper;

import java.util.Locale;

/**
 * Live contextual preview inside PlayerSettingsSheet:
 * - Appearance (0): real cover colors, rhythm background, particles, artwork, timestamps, seekbar & play/pause;
 * - Lyrics (1): real lyrics from LyricsRepository for the playing track (synced/unsynced + subtitle);
 * - Mini-player (2): real MiniPlayerUiHelper instance when a track is playing.
 */
@SuppressLint("ViewConstructor")
public class PlayerSettingsPreviewView extends FrameLayout implements NotificationCenter.NotificationCenterDelegate {

    public static final int MODE_APPEARANCE = 0;
    public static final int MODE_LYRICS = 1;
    public static final int MODE_MINI = 2;

    private static final String[] SAMPLE_MAIN = {
            "Lines rise smoothly in rhythm",
            "Active line glows in focus",
            "Following the music beat"
    };
    private static final String[] SAMPLE_TRANS = {
            "Строки плывут в такт музыке",
            "Активная строка мягко светится",
            "Следуя ритму композиции"
    };
    private static final String[] SAMPLE_ROMA = {
            "Stroki plyvut v takt muzyke",
            "Aktivnaya stroka myagko svetitsya",
            "Sleduya ritmu kompozitsii"
    };

    private static final float CARD_RADIUS_DP = 18f;
    private static final float COVER_RADIUS_DP = 14f;

    private final Theme.ResourcesProvider miniResourcesProvider;
    private final RhythmBackground rhythmBackground = new RhythmBackground();
    private final ImageReceiver coverReceiver = new ImageReceiver(this);
    private final ImageReceiver miniCoverReceiver = new ImageReceiver(this);

    private final PlayerPreviewTransport transport;
    private final FrameLayout miniHost;
    private final View miniBaseSurface;
    private final View miniTintSurface;
    private final View miniSelectorSurface;
    private final MiniPlayerUiHelper miniPlayerHelper;

    private final Paint cardPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint miniPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint coverPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint sheenPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Matrix sheenMatrix = new Matrix();
    private final LinearGradient sheen = new LinearGradient(0f, 0f, 1f, 1f,
            new int[]{0x00FFFFFF, 0x3CFFFFFF, 0x00FFFFFF}, null, Shader.TileMode.CLAMP);
    private final Paint badgePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint waveTrackPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint iconPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final TextPaint titlePaint = new TextPaint(Paint.ANTI_ALIAS_FLAG);
    private final TextPaint subtitlePaint = new TextPaint(Paint.ANTI_ALIAS_FLAG);
    private final TextPaint lyricActivePaint = new TextPaint(Paint.ANTI_ALIAS_FLAG);
    private final TextPaint lyricFillPaint = new TextPaint(Paint.ANTI_ALIAS_FLAG);
    private final TextPaint lyricDimPaint = new TextPaint(Paint.ANTI_ALIAS_FLAG);
    private final TextPaint lyricSubPaint = new TextPaint(Paint.ANTI_ALIAS_FLAG);
    private final TextPaint badgeTextPaint = new TextPaint(Paint.ANTI_ALIAS_FLAG);

    private final RectF miniRect = new RectF();
    private final RectF miniCoverRect = new RectF();
    private final RectF miniPlayRect = new RectF();
    private final RectF cardRect = new RectF();
    private final RectF coverRect = new RectF();
    private final RectF badgeRect = new RectF();
    private final Path clipPath = new Path();

    private int mode = MODE_APPEARANCE;
    private boolean playing;
    private long lastFrameMs;
    private float phaseTimeSec;
    private MessageObject boundMessage;
    private boolean hasRealCover;
    private PlayerColors themeColors;
    private PlayerColors coverColors;
    private LinearGradient coverFallbackGradient;
    private int lastGradientAccent;

    // Live playback & seek tracking
    private int lastObservedAudioSec = -1;
    private long lastAudioSecSyncMs;

    // Live lyrics lookup for the currently playing track
    private Lyrics realLyrics;
    private boolean lyricsLoading;
    private boolean lyricsError;
    private String lyricsLookupKey;
    private int lyricsRequestId;

    public PlayerSettingsPreviewView(Context context, Theme.ResourcesProvider resourcesProvider) {
        this(context, resourcesProvider, resourcesProvider);
    }

    public PlayerSettingsPreviewView(Context context, Theme.ResourcesProvider resourcesProvider, Theme.ResourcesProvider miniResourcesProvider) {
        super(context);
        this.miniResourcesProvider = miniResourcesProvider != null ? miniResourcesProvider : resourcesProvider;
        setWillNotDraw(false);

        titlePaint.setTypeface(AndroidUtilities.bold());
        titlePaint.setTextSize(dp(14f));
        subtitlePaint.setTextSize(dp(12f));
        lyricActivePaint.setTypeface(AndroidUtilities.bold());
        lyricActivePaint.setTextSize(dp(14.5f));
        lyricFillPaint.setTypeface(AndroidUtilities.bold());
        lyricFillPaint.setTextSize(dp(14.5f));
        lyricDimPaint.setTypeface(AndroidUtilities.bold());
        lyricDimPaint.setTextSize(dp(12.5f));
        lyricSubPaint.setTextSize(dp(11.5f));
        badgeTextPaint.setTypeface(AndroidUtilities.bold());
        badgeTextPaint.setTextSize(dp(10f));

        waveTrackPaint.setStyle(Paint.Style.STROKE);
        waveTrackPaint.setStrokeCap(Paint.Cap.ROUND);
        waveTrackPaint.setStrokeWidth(dpf2(2.6f));

        coverReceiver.setRoundRadius(dp(COVER_RADIUS_DP));
        miniCoverReceiver.setRoundRadius(dp(8));
        coverReceiver.setDelegate((imageReceiver, set, thumb, memCache) -> {
            if (set && boundMessage != null) {
                final MessageObject source = boundMessage;
                CoverColorExtractor.extract(source, imageReceiver, seed -> {
                    if (isAttachedToWindow() && source == boundMessage) {
                        NotificationCenter.getGlobalInstance().postNotificationName(NotificationCenter.playerColorsChanged);
                    }
                });
                invalidate();
            }
        });

        transport = new PlayerPreviewTransport(context);
        addView(transport, LayoutHelper.createFrame(LayoutHelper.MATCH_PARENT, PlayerPreviewTransport.HEIGHT_DP));

        miniHost = new FrameLayout(context) {
            @Override
            protected void dispatchDraw(@NonNull Canvas canvas) {
                super.dispatchDraw(canvas);
                final MessageObject playingObj = MediaController.getInstance().getPlayingMessageObject();
                if (playingObj != null && MiniPlayerUiHelper.isActive(miniPlayerHelper)) {
                    miniPlayerHelper.drawProgress(canvas, playingObj);
                }
            }
        };
        miniHost.setClipToOutline(true);
        miniHost.setOutlineProvider(new ViewOutlineProvider() {
            @Override
            public void getOutline(View view, Outline outline) {
                outline.setRoundRect(0, 0, view.getWidth(), view.getHeight(),
                        Math.min(dp(app.exteraless.player.PlayerStyle.miniCornerRadiusDp()), view.getHeight() / 2f));
            }
        });
        miniBaseSurface = new View(context);
        miniHost.addView(miniBaseSurface, LayoutHelper.createFrame(LayoutHelper.MATCH_PARENT, LayoutHelper.MATCH_PARENT));
        miniTintSurface = new View(context);
        miniHost.addView(miniTintSurface, LayoutHelper.createFrame(LayoutHelper.MATCH_PARENT, LayoutHelper.MATCH_PARENT));
        miniSelectorSurface = new View(context);
        miniHost.addView(miniSelectorSurface, LayoutHelper.createFrame(LayoutHelper.MATCH_PARENT, LayoutHelper.MATCH_PARENT));

        miniPlayerHelper = new MiniPlayerUiHelper(miniHost, this.miniResourcesProvider);
        miniPlayerHelper.onStyleApplied(true, null, null, null, null, null, null, miniTintSurface, miniSelectorSurface);
        miniHost.setVisibility(GONE);
        addView(miniHost, LayoutHelper.createFrame(LayoutHelper.MATCH_PARENT, miniPlayerHelper.getHeightDp(), Gravity.CENTER_VERTICAL, 12, 0, 12, 0));

        refresh();
    }

    public void setMode(int mode) {
        if (this.mode != mode) {
            this.mode = mode;
            transport.setVisibility(mode == MODE_APPEARANCE ? VISIBLE : GONE);
            refresh();
            requestLayout();
            invalidate();
        }
    }

    public int getPreferredHeightDp() {
        return mode == MODE_MINI ? Math.max(68, miniHost.getVisibility() == VISIBLE ? miniPlayerHelper.getHeightDp() + 12 : 68) : mode == MODE_LYRICS ? 156 : PlayerPreviewTransport.HEIGHT_DP;
    }

    public void refresh() {
        themeColors = PlayerColors.fromTheme(miniResourcesProvider);
        final MessageObject rawPlaying = MediaController.getInstance().getPlayingMessageObject();
        final MessageObject music = rawPlaying != null && rawPlaying.isMusic() ? rawPlaying : null;
        if (music != boundMessage) {
            boundMessage = music;
            lastObservedAudioSec = -1;
            lastAudioSecSyncMs = SystemClock.uptimeMillis();
            resetLyrics();
            bindArtwork();
        }
        playing = music != null && !MediaController.getInstance().isMessagePaused();

        final Integer seed = boundMessage != null ? CoverColorExtractor.getCachedSeed(boundMessage) : null;
        if (seed != null && seed != CoverColorExtractor.NO_SEED) {
            coverColors = PlayerColors.fromSeed(seed, themeColors.dark);
            final int[] glow = CoverColorExtractor.getCachedGlow(boundMessage);
            if (glow != null) {
                coverColors.setCoverGlow(glow);
            }
        } else if (music != null) {
            coverColors = themeColors; // No artwork: match the real player's theme fallback.
        } else {
            final int demoSeed = ColorUtils.blendARGB(themeColors.accent, 0xFF5C8DF6, 0.25f);
            coverColors = PlayerColors.fromSeed(demoSeed, themeColors.dark);
        }

        final PlayerColors activeCard = ExteraConfig.getPlayerCoverColors() ? coverColors : themeColors;
        transport.bind(music, activeCard, playing);
        rhythmBackground.setColors(activeCard.glow, activeCard.background, activeCard.dark);
        rhythmBackground.setActive(ExteraConfig.getPlayerCoverColors() && ExteraConfig.getPlayerRhythmBackground());
        rhythmBackground.setAnimating(playing && boundMessage != null && ExteraConfig.getPlayerCoverColors() && ExteraConfig.getPlayerRhythmBackground());
        rhythmBackground.setParticlesEnabled(playing && boundMessage != null && ExteraConfig.getPlayerCoverColors() && ExteraConfig.getPlayerParticles());

        if (lastGradientAccent != coverColors.accent || coverFallbackGradient == null) {
            lastGradientAccent = coverColors.accent;
            coverFallbackGradient = new LinearGradient(0f, 0f, dp(88), dp(88),
                    coverColors.accent, coverColors.tonal, Shader.TileMode.CLAMP);
        }

        miniBaseSurface.setBackgroundColor(Theme.getColor(Theme.key_windowBackgroundWhite, miniResourcesProvider));
        updateMiniHostVisibility();
        if (mode == MODE_LYRICS && isAttachedToWindow()) ensureLyricsLoaded();
        invalidate();
    }

    private void bindArtwork() {
        if (boundMessage == null) {
            coverReceiver.clearImage();
            miniCoverReceiver.clearImage();
            hasRealCover = false;
            return;
        }
        final boolean big = PlayerCovers.setCover(coverReceiver, boundMessage, 180, true);
        final boolean small = PlayerCovers.setMiniCover(miniCoverReceiver, boundMessage, 72);
        hasRealCover = big || small;
    }

    private void resetLyrics() {
        ++lyricsRequestId;
        realLyrics = null;
        lyricsLookupKey = null;
        lyricsLoading = false;
        lyricsError = false;
    }

    void recycle() {
        transport.recycle();
    }

    private void updateMiniHostVisibility() {
        final MessageObject rawPlaying = MediaController.getInstance().getPlayingMessageObject();
        final boolean showLiveMini = mode == MODE_MINI && rawPlaying != null;
        miniHost.setVisibility(showLiveMini ? VISIBLE : GONE);
        miniHost.invalidateOutline();
        if (showLiveMini) {
            miniPlayerHelper.bind(rawPlaying, false);
            final android.view.ViewGroup.LayoutParams lp = miniHost.getLayoutParams();
            final int height = dp(miniPlayerHelper.getHeightDp());
            if (lp.height != height) {
                lp.height = height;
                miniHost.setLayoutParams(lp);
                requestLayout();
            }
            miniPlayerHelper.updateColors();
        }
    }

    private void ensureLyricsLoaded() {
        if (boundMessage == null) {
            realLyrics = null;
            lyricsLookupKey = null;
            lyricsLoading = false;
            lyricsError = false;
            return;
        }
        final TrackQuery query = TrackQuery.forMessage(boundMessage);
        final String key = (query != null ? LyricsRepository.key(query) : "") + "\u0002"
                + boundMessage.getId() + "\u0002" + ExteraConfig.getLyricsOnline() + "\u0002"
                + ExteraConfig.getLyricsProviders().hashCode();
        if (key.equals(lyricsLookupKey)) {
            return;
        }
        lyricsLookupKey = key;
        final int request = ++lyricsRequestId;
        lyricsError = false;

        final Lyrics fromTags = LyricsRepository.fromTags(boundMessage);
        if (fromTags != null) {
            realLyrics = fromTags;
            lyricsLoading = false;
            return;
        }
        if (query == null) {
            realLyrics = null;
            lyricsLoading = false;
            return;
        }
        final Lyrics cached = LyricsRepository.getCached(query);
        if (cached != null) {
            realLyrics = cached;
            lyricsLoading = false;
            return;
        }
        if (!ExteraConfig.getLyricsOnline()) {
            realLyrics = null;
            lyricsLoading = true;
            LyricsRepository.loadCached(query, (lyrics, status) -> {
                if (request != lyricsRequestId) {
                    return;
                }
                realLyrics = lyrics;
                lyricsLoading = false;
                invalidate();
            });
            return;
        }
        if (LyricsRepository.isKnownMissing(query)) {
            realLyrics = null;
            lyricsLoading = false;
            return;
        }
        realLyrics = null;
        lyricsLoading = true;
        LyricsRepository.fetch(query, (lyrics, status) -> {
            if (request != lyricsRequestId) {
                return;
            }
            realLyrics = lyrics;
            lyricsLoading = false;
            lyricsError = lyrics == null && status == LyricsRepository.STATUS_ERROR;
            invalidate();
        });
    }

    @Override
    protected void onMeasure(int widthMeasureSpec, int heightMeasureSpec) {
        final int w = MeasureSpec.getSize(widthMeasureSpec);
        final int h = dp(getPreferredHeightDp());
        super.onMeasure(
                MeasureSpec.makeMeasureSpec(w, MeasureSpec.EXACTLY),
                MeasureSpec.makeMeasureSpec(h, MeasureSpec.EXACTLY)
        );
    }

    @Override
    protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        coverReceiver.onAttachedToWindow();
        miniCoverReceiver.onAttachedToWindow();
        NotificationCenter.getGlobalInstance().addObserver(this, NotificationCenter.playerColorsChanged);
        NotificationCenter.getGlobalInstance().addObserver(this, NotificationCenter.playerArtworkReady);
        NotificationCenter.getGlobalInstance().addObserver(this, NotificationCenter.messagePlayingSpeedChanged);
        for (int account = 0; account < UserConfig.MAX_ACCOUNT_COUNT; account++) {
            NotificationCenter nc = NotificationCenter.getInstance(account);
            nc.addObserver(this, NotificationCenter.messagePlayingDidStart);
            nc.addObserver(this, NotificationCenter.messagePlayingDidReset);
            nc.addObserver(this, NotificationCenter.messagePlayingPlayStateChanged);
            nc.addObserver(this, NotificationCenter.messagePlayingProgressDidChanged);
            nc.addObserver(this, NotificationCenter.audioInfoLoaded);
        }
        lastFrameMs = SystemClock.uptimeMillis();
        refresh();
    }

    @Override
    protected void onDetachedFromWindow() {
        super.onDetachedFromWindow();
        coverReceiver.onDetachedFromWindow();
        miniCoverReceiver.onDetachedFromWindow();
        NotificationCenter.getGlobalInstance().removeObserver(this, NotificationCenter.playerColorsChanged);
        NotificationCenter.getGlobalInstance().removeObserver(this, NotificationCenter.playerArtworkReady);
        NotificationCenter.getGlobalInstance().removeObserver(this, NotificationCenter.messagePlayingSpeedChanged);
        for (int account = 0; account < UserConfig.MAX_ACCOUNT_COUNT; account++) {
            NotificationCenter nc = NotificationCenter.getInstance(account);
            nc.removeObserver(this, NotificationCenter.messagePlayingDidStart);
            nc.removeObserver(this, NotificationCenter.messagePlayingDidReset);
            nc.removeObserver(this, NotificationCenter.messagePlayingPlayStateChanged);
            nc.removeObserver(this, NotificationCenter.messagePlayingProgressDidChanged);
            nc.removeObserver(this, NotificationCenter.audioInfoLoaded);
        }
        resetLyrics();
    }

    @Override
    public void didReceivedNotification(int id, int account, Object... args) {
        if (id == NotificationCenter.messagePlayingProgressDidChanged) {
            final MessageObject mo = MediaController.getInstance().getPlayingMessageObject();
            if (mode == MODE_MINI && mo != null && miniHost.getVisibility() == VISIBLE) {
                miniHost.invalidate();
            } else if (mo != null && mo == boundMessage) {
                if (mo.audioProgressSec != lastObservedAudioSec) {
                    lastObservedAudioSec = mo.audioProgressSec;
                    lastAudioSecSyncMs = SystemClock.uptimeMillis();
                }
                if (mode == MODE_APPEARANCE) transport.updateProgress(true);
                if (mode == MODE_LYRICS) invalidate();
            }
            return;
        }
        if (id == NotificationCenter.playerArtworkReady) {
            final com.exteragram.messenger.player.TrackQuery query = com.exteragram.messenger.player.TrackQuery.forMessage(boundMessage);
            if (query == null || args.length != 1 || !query.key().equals(args[0])) return;
            bindArtwork();
        }
        if (id == NotificationCenter.audioInfoLoaded) {
            if (boundMessage == null || args.length == 0 || args[0] != boundMessage) return;
            bindArtwork();
            resetLyrics();
        }
        refresh();
    }

    @Override
    protected void onDraw(@NonNull Canvas canvas) {
        final int w = getWidth();
        final int h = getHeight();
        if (w <= 0 || h <= 0) {
            return;
        }

        final long now = SystemClock.uptimeMillis();
        final float dt = lastFrameMs == 0 ? 0.016f : Math.min(0.05f, (now - lastFrameMs) / 1000f);
        lastFrameMs = now;
        final boolean realActivePlaying = playing && boundMessage != null;
        if (realActivePlaying) {
            phaseTimeSec += dt;
        }

        final int padX = dp(12);
        final int padY = dp(6);

        if (mode == MODE_MINI) {
            if (miniHost.getVisibility() != VISIBLE) {
                drawMiniFallbackPreview(canvas, padX, padY, w - padX, h - padY);
            }
        } else if (mode == MODE_LYRICS) {
            drawLyricsOnlyPreview(canvas, padX, padY, w - padX, h - padY);
        } else {
            drawAppearancePreview(canvas, padX, padY, w - padX, h - padY);
        }

        if (realActivePlaying && (mode == MODE_LYRICS || (mode == MODE_APPEARANCE &&
                (ExteraConfig.getPlayerMotionCovers() || (ExteraConfig.getPlayerCoverColors() && ExteraConfig.getPlayerParticles()))))) {
            postInvalidateOnAnimation();
        }
    }

    private void drawMiniFallbackPreview(Canvas canvas, float left, float top, float right, float bottom) {
        miniRect.set(left, top, right, bottom);
        final boolean miniCoverOn = ExteraConfig.getPlayerMiniCoverColors();
        final int coverMode = app.exteraless.player.PlayerStyle.miniCover();
        final int progressMode = app.exteraless.appearance.AppearanceConfig.playerMiniProgress.Int();
        final boolean showArtist = app.exteraless.appearance.AppearanceConfig.miniPlayerShowArtist.Bool();
        final int miniAccent = miniCoverOn
                ? PlayerColors.getMiniPlayerAccent(coverColors.accent, miniResourcesProvider)
                : themeColors.accent;
        final int baseMiniSurface = Theme.getColor(Theme.key_windowBackgroundWhite, miniResourcesProvider);
        final int miniBg = miniCoverOn
                ? ColorUtils.blendARGB(baseMiniSurface, coverColors.tonal, themeColors.dark ? 0.42f : 0.30f)
                : baseMiniSurface;
        miniPaint.setColor(miniBg);
        final float miniRadius = Math.min(dp(app.exteraless.player.PlayerStyle.miniCornerRadiusDp()), miniRect.height() / 2f);
        canvas.drawRoundRect(miniRect, miniRadius, miniRadius, miniPaint);

        final float textLeft;
        if (coverMode != app.exteraless.player.PlayerStyle.MINI_COVER_HIDDEN) {
            final int mcSize = dp(34);
            miniCoverRect.set(miniRect.left + dp(10), miniRect.centerY() - mcSize / 2f, miniRect.left + dp(10) + mcSize, miniRect.centerY() + mcSize / 2f);
            drawCoverArtwork(canvas, miniCoverRect, miniCoverReceiver,
                    app.exteraless.player.PlayerStyle.miniCoverRadiusPx(mcSize), false, false);
            textLeft = miniCoverRect.right + dp(12);
        } else {
            textLeft = miniRect.left + dp(14);
        }

        final float textMaxW = miniRect.right - dp(58) - textLeft;
        final int miniTitleColor = Theme.getColor(Theme.key_windowBackgroundWhiteBlackText, miniResourcesProvider);
        final int miniSubColor = Theme.getColor(Theme.key_windowBackgroundWhiteGrayText, miniResourcesProvider);
        titlePaint.setColor(miniTitleColor);
        subtitlePaint.setColor(miniSubColor);
        final String ellipsizedTitle = TextUtils.ellipsize(getString(R.string.OEPlayerStyleMini), titlePaint, Math.max(0f, textMaxW), TextUtils.TruncateAt.END).toString();
        if (showArtist) {
            canvas.drawText(ellipsizedTitle, textLeft, miniRect.centerY() - dp(1.5f), titlePaint);
            canvas.drawText(TextUtils.ellipsize(getString(R.string.AudioUnknownArtist), subtitlePaint, Math.max(0f, textMaxW), TextUtils.TruncateAt.END).toString(),
                    textLeft, miniRect.centerY() + dp(13.5f), subtitlePaint);
        } else {
            canvas.drawText(ellipsizedTitle, textLeft, miniRect.centerY() + dp(5f), titlePaint);
        }

        final float ringR = dp(14);
        miniPlayRect.set(miniRect.right - dp(26) - ringR, miniRect.centerY() - ringR, miniRect.right - dp(26) + ringR, miniRect.centerY() + ringR);
        if (progressMode == 0 || progressMode == 1) {
            waveTrackPaint.setColor(ColorUtils.setAlphaComponent(miniAccent, 65));
            canvas.drawOval(miniPlayRect, waveTrackPaint);
        } else if (progressMode == 2) {
            final float ly = miniRect.bottom - dp(3);
            final float lx = miniRect.left + dp(14);
            final float rx = miniRect.right - dp(14);
            waveTrackPaint.setColor(ColorUtils.setAlphaComponent(miniAccent, 65));
            canvas.drawLine(lx, ly, rx, ly, waveTrackPaint);
        }
        iconPaint.setColor(miniTitleColor);
        drawPlayPauseIcon(canvas, miniPlayRect.centerX(), miniPlayRect.centerY(), dp(4.5f), false, iconPaint);
    }

    private void drawAppearancePreview(Canvas canvas, float left, float top, float right, float bottom) {
        cardRect.set(left, top, right, bottom);
        final float cardR = dp(CARD_RADIUS_DP);
        final boolean coverOn = ExteraConfig.getPlayerCoverColors();
        final boolean rhythmOn = ExteraConfig.getPlayerRhythmBackground();
        final boolean particlesOn = ExteraConfig.getPlayerParticles();
        final boolean motionOn = ExteraConfig.getPlayerMotionCovers();
        final boolean canvasOn = ExteraConfig.getPlayerYandexCanvas();
        final PlayerColors pal = coverOn ? coverColors : themeColors;
        final boolean livePlaying = boundMessage != null && playing;

        cardPaint.setShader(null);
        cardPaint.setColor(pal.background);
        canvas.drawRoundRect(cardRect, cardR, cardR, cardPaint);

        final float covSize = dp(PlayerPreviewTransport.COVER_DP);
        final float coverLeft = dp(PlayerPreviewTransport.COVER_LEFT_DP);
        final float coverTop = dp(PlayerPreviewTransport.COVER_TOP_DP);
        coverRect.set(coverLeft, coverTop, coverLeft + covSize, coverTop + covSize);

        canvas.save();
        clipPath.rewind();
        clipPath.addRoundRect(cardRect, cardR, cardR, Path.Direction.CW);
        canvas.clipPath(clipPath);
        if (coverOn && rhythmOn) {
            rhythmBackground.setParticlesEnabled(livePlaying && particlesOn);
            if (rhythmBackground.draw(canvas, cardRect, cardR, coverRect, dp(COVER_RADIUS_DP), 1f, 0f)) {
                postInvalidateOnAnimation();
            }
        } else if (particlesOn && coverOn && livePlaying) {
            drawAmbientParticles(canvas, cardRect, coverRect, pal);
        }
        canvas.restore();

        drawCoverArtwork(canvas, coverRect, coverReceiver, dp(COVER_RADIUS_DP), motionOn && livePlaying, canvasOn);
    }

    private long getLivePositionMs(MessageObject msg) {
        if (msg == null) {
            return 0L;
        }
        final int sec = Math.max(0, msg.audioProgressSec);
        if (sec != lastObservedAudioSec) {
            lastObservedAudioSec = sec;
            lastAudioSecSyncMs = SystemClock.uptimeMillis();
        }
        long baseMs = sec * 1000L;
        if (playing && lastAudioSecSyncMs > 0) {
            final long delta = Math.max(0L, Math.min(800L, SystemClock.uptimeMillis() - lastAudioSecSyncMs));
            baseMs += delta;
        }
        final long maxMs = (long) (Math.max(1.0, msg.getDuration()) * 1000.0);
        return Math.min(baseMs, maxMs);
    }

    private void drawLyricsOnlyPreview(Canvas canvas, float left, float top, float right, float bottom) {
        cardRect.set(left, top, right, bottom);
        final float cardR = dp(CARD_RADIUS_DP);
        final PlayerColors pal = ExteraConfig.getPlayerCoverColors() ? coverColors : themeColors;

        cardPaint.setShader(null);
        cardPaint.setColor(pal.background);
        canvas.drawRoundRect(cardRect, cardR, cardR, cardPaint);

        final boolean online = ExteraConfig.getLyricsOnline();
        final int progressMode = ExteraConfig.getLyricsProgress();
        final int animStyle = ExteraConfig.getLyricsAnimStyle();
        final int subtitleMode = ExteraConfig.getLyricsSubtitle();

        final float contentLeft = cardRect.left + dp(16);
        final float contentRight = cardRect.right - dp(16);
        final float contentW = Math.max(0f, contentRight - contentLeft);

        String chipLabel;
        if (boundMessage != null && realLyrics != null && !TextUtils.isEmpty(realLyrics.getCreditName())) {
            chipLabel = realLyrics.getCreditName();
        } else if (boundMessage != null && realLyrics != null && realLyrics.source == Lyrics.SOURCE_FILE) {
            chipLabel = getString(R.string.PlayerLyrics);
        } else {
            chipLabel = online
                    ? String.format(Locale.US, "%s (%d/%d)", getString(R.string.PlayerLyrics), ExteraConfig.getLyricsProviders().size(), LyricsProvider.values().length)
                    : getString(R.string.BlurOff);
        }
        final float chipW = badgeTextPaint.measureText(chipLabel) + dp(14);
        badgeRect.set(contentLeft, cardRect.top + dp(12), Math.min(contentRight, contentLeft + chipW), cardRect.top + dp(30));
        badgePaint.setColor(online || (realLyrics != null) ? pal.accent : ColorUtils.setAlphaComponent(pal.text, 40));
        canvas.drawRoundRect(badgeRect, dp(9), dp(9), badgePaint);
        badgeTextPaint.setColor(online || (realLyrics != null) ? pal.onAccent : ColorUtils.setAlphaComponent(pal.text, 180));
        canvas.drawText(TextUtils.ellipsize(chipLabel, badgeTextPaint, Math.max(0f, badgeRect.width() - dp(12)), TextUtils.TruncateAt.END).toString(),
                badgeRect.left + dp(7), badgeRect.centerY() + dp(3.5f), badgeTextPaint);

        final String prevText;
        final String activeStr;
        final String nextText;
        String subStr = null;
        float lineFrac;

        if (boundMessage != null) {
            if (realLyrics == null) {
                lyricDimPaint.setColor(ColorUtils.setAlphaComponent(pal.textSecondary, 180));
                final String msg = lyricsLoading
                        ? getString(R.string.Loading)
                        : (lyricsError ? getString(R.string.LyricsErrorTitle) : getString(R.string.LyricsNotFoundTitle));
                canvas.drawText(TextUtils.ellipsize(msg, lyricDimPaint, contentW, TextUtils.TruncateAt.END).toString(),
                        contentLeft, cardRect.top + dp(78), lyricDimPaint);
                return;
            }
            if (realLyrics.instrumental || realLyrics.lines.isEmpty()) {
                lyricDimPaint.setColor(ColorUtils.setAlphaComponent(pal.textSecondary, 190));
                canvas.drawText(TextUtils.ellipsize(getString(R.string.LyricsInstrumentalTitle), lyricDimPaint, contentW, TextUtils.TruncateAt.END).toString(),
                        contentLeft, cardRect.top + dp(78), lyricDimPaint);
                return;
            }
            if (realLyrics.synced) {
                final long posMs = getLivePositionMs(boundMessage);
                int idx = realLyrics.indexAt(posMs);
                if (idx < 0) {
                    idx = findNonBlankLine(realLyrics, 0, 1);
                }
                if (idx < 0) {
                    return;
                }
                final Lyrics.Line cur = realLyrics.lines.get(idx);
                final int pIdx = findNonBlankLine(realLyrics, idx - 1, -1);
                final int nIdx = findNonBlankLine(realLyrics, idx + 1, 1);
                prevText = pIdx >= 0 ? realLyrics.lines.get(pIdx).text : "";
                activeStr = cur.text;
                nextText = nIdx >= 0 ? realLyrics.lines.get(nIdx).text : "";
                final long endTime = nIdx >= 0 ? realLyrics.lines.get(nIdx).time : cur.time + 3000L;
                final long span = Math.max(500L, endTime - cur.time);
                lineFrac = Utilities.clamp01((posMs - cur.time) / (float) span);
                if (subtitleMode == LyricsView.SUBTITLE_TRANSLATION && !TextUtils.isEmpty(cur.translation)) {
                    subStr = cur.translation;
                } else if (subtitleMode == LyricsView.SUBTITLE_ROMANIZATION && !TextUtils.isEmpty(cur.romanization)) {
                    subStr = cur.romanization;
                }
            } else {
                final float p = Utilities.clamp01(boundMessage.audioProgress);
                final int count = realLyrics.lines.size();
                final int idx = Math.min(count - 1, Math.max(0, (int) (p * count)));
                final Lyrics.Line cur = realLyrics.lines.get(idx);
                final int pIdx = findNonBlankLine(realLyrics, idx - 1, -1);
                final int nIdx = findNonBlankLine(realLyrics, idx + 1, 1);
                prevText = pIdx >= 0 ? realLyrics.lines.get(pIdx).text : "";
                activeStr = cur.text;
                nextText = nIdx >= 0 ? realLyrics.lines.get(nIdx).text : "";
                lineFrac = 1f;
                if (subtitleMode == LyricsView.SUBTITLE_TRANSLATION && !TextUtils.isEmpty(cur.translation)) {
                    subStr = cur.translation;
                } else if (subtitleMode == LyricsView.SUBTITLE_ROMANIZATION && !TextUtils.isEmpty(cur.romanization)) {
                    subStr = cur.romanization;
                }
            }
        } else {
            prevText = SAMPLE_MAIN[0];
            activeStr = SAMPLE_MAIN[1];
            nextText = SAMPLE_MAIN[2];
            lineFrac = 0.65f;
            if (subtitleMode == LyricsView.SUBTITLE_TRANSLATION) {
                subStr = SAMPLE_TRANS[1];
            } else if (subtitleMode == LyricsView.SUBTITLE_ROMANIZATION) {
                subStr = SAMPLE_ROMA[1];
            }
        }

        final float enter = Math.min(1f, lineFrac / 0.2f);
        final float scale = animStyle == LyricsView.ANIM_HEARTGRAM ? 1f + 0.05f * Math.min(1f, enter * 1.25f) : 0.97f + 0.03f * enter;
        final float shiftY = (1f - enter) * dp(animStyle == LyricsView.ANIM_HEARTGRAM ? 6f : 3f);

        final float line1Y = cardRect.top + dp(52);
        final float activeY = cardRect.top + dp(78) + shiftY;
        final float subY = activeY + dp(17);
        final float line3Y = subStr == null ? activeY + dp(25) : subY + dp(20);

        lyricDimPaint.setColor(ColorUtils.setAlphaComponent(pal.text, 120));
        if (!TextUtils.isEmpty(prevText)) {
            canvas.drawText(TextUtils.ellipsize(prevText, lyricDimPaint, contentW, TextUtils.TruncateAt.END).toString(), contentLeft, line1Y, lyricDimPaint);
        }

        final String ellipsizedActive = TextUtils.ellipsize(activeStr, lyricActivePaint, contentW * 0.94f, TextUtils.TruncateAt.END).toString();
        canvas.save();
        canvas.scale(scale, scale, contentLeft, activeY);
        lyricActivePaint.setColor(ColorUtils.setAlphaComponent(pal.text, progressMode == LyricsView.PROGRESS_NONE ? 255 : 130));
        canvas.drawText(ellipsizedActive, contentLeft, activeY, lyricActivePaint);

        if (progressMode != LyricsView.PROGRESS_NONE) {
            final float strW = lyricActivePaint.measureText(ellipsizedActive);
            canvas.save();
            if (progressMode == LyricsView.PROGRESS_HORIZONTAL) {
                canvas.clipRect(contentLeft, activeY - dp(18), contentLeft + strW * lineFrac, activeY + dp(6));
            } else {
                final float fillH = dp(18) * lineFrac;
                canvas.clipRect(contentLeft, activeY - dp(15), contentLeft + strW + dp(4), activeY - dp(15) + fillH);
            }
            lyricFillPaint.setColor(pal.text);
            canvas.drawText(ellipsizedActive, contentLeft, activeY, lyricFillPaint);
            canvas.restore();
        }
        canvas.restore();

        if (!TextUtils.isEmpty(subStr) && subY < cardRect.bottom - dp(12)) {
            lyricSubPaint.setColor(ColorUtils.setAlphaComponent(pal.textSecondary, 210));
            canvas.drawText(TextUtils.ellipsize(subStr, lyricSubPaint, contentW, TextUtils.TruncateAt.END).toString(), contentLeft, subY, lyricSubPaint);
        }
        if (!TextUtils.isEmpty(nextText) && line3Y < cardRect.bottom - dp(6)) {
            canvas.drawText(TextUtils.ellipsize(nextText, lyricDimPaint, contentW, TextUtils.TruncateAt.END).toString(), contentLeft, line3Y, lyricDimPaint);
        }
    }

    private static int findNonBlankLine(Lyrics lyrics, int start, int dir) {
        if (lyrics == null || lyrics.lines == null) {
            return -1;
        }
        for (int i = start; i >= 0 && i < lyrics.lines.size(); i += dir) {
            if (!lyrics.lines.get(i).isBlank()) {
                return i;
            }
        }
        return -1;
    }

    private void drawCoverArtwork(Canvas canvas, RectF rect, ImageReceiver receiver, float radius, boolean motion, boolean yandexCanvas) {
        canvas.save();
        if (motion) {
            final float scale = 1f + 0.03f * (float) Math.sin(phaseTimeSec * 2.4f);
            canvas.scale(scale, scale, rect.centerX(), rect.centerY());
        }
        if (hasRealCover && receiver.hasBitmapImage()) {
            receiver.setImageCoords(rect.left, rect.top, rect.width(), rect.height());
            receiver.draw(canvas);
        } else {
            coverPaint.setShader(coverFallbackGradient);
            canvas.drawRoundRect(rect, radius, radius, coverPaint);
            iconPaint.setColor(coverColors.onAccent);
            final float cx = rect.centerX();
            final float cy = rect.centerY();
            final float r = rect.width() * 0.13f;
            canvas.drawCircle(cx - r * 0.5f, cy + r * 0.8f, r, iconPaint);
            iconPaint.setStrokeWidth(Math.max(dpf2(1.5f), r * 0.45f));
            iconPaint.setStyle(Paint.Style.STROKE);
            canvas.drawLine(cx + r * 0.35f, cy + r * 0.8f, cx + r * 0.35f, cy - r * 1.4f, iconPaint);
            iconPaint.setStyle(Paint.Style.FILL);
            canvas.drawRoundRect(cx + r * 0.15f, cy - r * 1.6f, cx + r * 1.5f, cy - r * 0.85f, r * 0.3f, r * 0.3f, iconPaint);
        }
        if (motion) {
            final float sweep = (float) Math.sin(phaseTimeSec * 1.9f) * 0.5f + 0.5f;
            final float sx = rect.left + rect.width() * sweep;
            sheenMatrix.setScale(rect.width(), rect.height());
            sheenMatrix.postTranslate(sx - rect.width() * 0.5f, rect.top);
            sheen.setLocalMatrix(sheenMatrix);
            sheenPaint.setShader(sheen);
            canvas.drawRoundRect(rect, radius, radius, sheenPaint);
        }
        if (yandexCanvas && rect.width() >= dp(50)) {
            badgePaint.setColor(0x99000000);
            badgeRect.set(rect.left + dp(5), rect.top + dp(5), rect.left + dp(49), rect.top + dp(20));
            canvas.drawRoundRect(badgeRect, dp(7), dp(7), badgePaint);
            badgeTextPaint.setColor(Color.WHITE);
            canvas.drawText("CANVAS", badgeRect.left + dp(5), badgeRect.centerY() + dp(3.5f), badgeTextPaint);
        }
        canvas.restore();
    }

    private void drawAmbientParticles(Canvas canvas, RectF card, RectF cover, PlayerColors pal) {
        for (int i = 0; i < 14; i++) {
            final float seed = i * 1.73f;
            final float t = (phaseTimeSec * 0.45f + seed) % 1f;
            final double ang = seed * 2.4 + t * 0.8;
            final float dist = dp(42) + t * dp(75);
            final float px = cover.centerX() + (float) Math.cos(ang) * dist;
            final float py = cover.centerY() + (float) Math.sin(ang) * dist;
            if (!card.contains(px, py)) {
                continue;
            }
            final float alpha = (float) Math.sin(t * Math.PI) * 0.55f;
            badgePaint.setColor(ColorUtils.setAlphaComponent(pal.glow[i % pal.glow.length], (int) (255 * alpha)));
            canvas.drawCircle(px, py, dpf2(1.4f + (i % 3) * 0.6f), badgePaint);
        }
    }

    private static void drawPlayPauseIcon(Canvas canvas, float cx, float cy, float r, boolean playing, Paint paint) {
        if (playing) {
            final float barW = Math.max(dpf2(2f), r * 0.42f);
            final float gap = r * 0.34f;
            canvas.drawRoundRect(cx - gap - barW, cy - r, cx - gap, cy + r, barW * 0.4f, barW * 0.4f, paint);
            canvas.drawRoundRect(cx + gap, cy - r, cx + gap + barW, cy + r, barW * 0.4f, barW * 0.4f, paint);
        } else {
            final Path p = new Path();
            p.moveTo(cx - r * 0.55f, cy - r);
            p.lineTo(cx + r * 0.95f, cy);
            p.lineTo(cx - r * 0.55f, cy + r);
            p.close();
            canvas.drawPath(p, paint);
        }
    }
}
