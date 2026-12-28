package app.heartgram.settings;

import android.content.Context;
import android.os.Handler;

import androidx.media3.exoplayer.DefaultRenderersFactory;
import androidx.media3.exoplayer.Renderer;
import androidx.media3.exoplayer.mediacodec.MediaCodecAdapter;
import androidx.media3.exoplayer.mediacodec.MediaCodecSelector;
import androidx.media3.exoplayer.video.MediaCodecVideoRenderer;
import androidx.media3.exoplayer.video.VideoRendererEventListener;

import java.util.ArrayList;

/** Only the local wallpaper uses this factory. Skip presentation before the texture and filters. */
final class WallpaperRenderers extends DefaultRenderersFactory {
    private final int fps;

    WallpaperRenderers(Context context, int fps) {
        super(context);
        this.fps = fps;
    }

    @Override protected void buildVideoRenderers(Context context, int extensionRendererMode,
            MediaCodecSelector selector, boolean fallback, Handler handler, VideoRendererEventListener listener,
            long joiningTimeMs, ArrayList<Renderer> out) {
        out.add(new LimitedRenderer(new MediaCodecVideoRenderer.Builder(context)
                .setCodecAdapterFactory(getCodecAdapterFactory())
                .setMediaCodecSelector(selector)
                .setAllowedJoiningTimeMs(joiningTimeMs)
                .setEnableDecoderFallback(fallback)
                .setEventHandler(handler)
                .setEventListener(listener)
                .setMaxDroppedFramesToNotify(MAX_DROPPED_VIDEO_FRAME_COUNT_TO_NOTIFY), fps));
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
