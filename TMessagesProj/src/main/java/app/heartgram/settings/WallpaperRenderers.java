package app.heartgram.settings;

import android.content.Context;
import android.os.Handler;

import androidx.media3.exoplayer.DefaultRenderersFactory;
import androidx.media3.exoplayer.Renderer;
import androidx.media3.exoplayer.RenderersFactory;
import androidx.media3.exoplayer.audio.AudioRendererEventListener;
import androidx.media3.exoplayer.mediacodec.MediaCodecAdapter;
import androidx.media3.exoplayer.metadata.MetadataOutput;
import androidx.media3.exoplayer.text.TextOutput;
import androidx.media3.exoplayer.video.MediaCodecVideoRenderer;
import androidx.media3.exoplayer.video.VideoRendererEventListener;

/** A silent local wallpaper only needs a video renderer, even at the original frame rate. */
final class WallpaperRenderers implements RenderersFactory {
    private final Context context;
    private final int fps;

    WallpaperRenderers(Context context, int fps) {
        this.context = context;
        this.fps = fps;
    }

    @Override public Renderer[] createRenderers(Handler handler, VideoRendererEventListener listener,
            AudioRendererEventListener audio, TextOutput text, MetadataOutput metadata) {
        var builder = new MediaCodecVideoRenderer.Builder(context)
                .setAllowedJoiningTimeMs(DefaultRenderersFactory.DEFAULT_ALLOWED_VIDEO_JOINING_TIME_MS)
                .setEventHandler(handler)
                .setEventListener(listener)
                .setMaxDroppedFramesToNotify(DefaultRenderersFactory.MAX_DROPPED_VIDEO_FRAME_COUNT_TO_NOTIFY)
                // Allow async codecs to wake the player when a buffer is due.
                .setEnableDurationToProgressUs(true);
        return new Renderer[]{fps == 0 ? builder.build() : new LimitedRenderer(builder, fps)};
    }

    private static final class LimitedRenderer extends MediaCodecVideoRenderer {
        private final WallpaperPlayback.FrameGate gate;

        LimitedRenderer(Builder builder, int fps) {
            super(builder);
            gate = new WallpaperPlayback.FrameGate(fps);
        }

        @Override protected void renderOutputBufferV21(MediaCodecAdapter codec, int index,
                                                        long presentationTimeUs, long releaseTimeNs) {
            if (gate.render(presentationTimeUs)) {
                super.renderOutputBufferV21(codec, index, presentationTimeUs, releaseTimeNs);
            } else {
                skipOutputBuffer(codec, index, presentationTimeUs);
            }
        }
    }
}
