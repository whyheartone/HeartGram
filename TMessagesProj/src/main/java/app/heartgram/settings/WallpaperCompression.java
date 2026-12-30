package app.heartgram.settings;

import android.media.MediaExtractor;
import android.media.MediaFormat;
import android.net.Uri;
import android.os.Process;

import androidx.core.content.FileProvider;

import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.ApplicationLoader;
import org.telegram.messenger.MediaController;
import org.telegram.messenger.VideoEditedInfo;
import org.telegram.messenger.video.MediaCodecVideoConvertor;

import java.io.File;
import java.io.IOException;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;
import java.util.function.IntConsumer;

/** Separate from the outgoing media queue. Only a confirmed draft starts an encoder. */
final class WallpaperCompression implements MediaController.VideoConvertorListener {
    private static final ThreadPoolExecutor worker = new ThreadPoolExecutor(0, 1, 10, TimeUnit.SECONDS,
            new LinkedBlockingQueue<>(), task -> new Thread(() -> {
                Process.setThreadPriority(Process.THREAD_PRIORITY_BACKGROUND);
                task.run();
            }, "WallpaperImport"));
    private static boolean cleaned;
    private final Uri source;
    private volatile boolean cancelled;
    private IntConsumer progress;
    private int percent;

    WallpaperCompression(Uri source) {
        this.source = source;
    }

    record Plan(int width, int height, int fps, int bitrate) {
        static Plan forVideo(int w, int h, int rotation, int rate) {
            if (w <= 0 || h <= 0 || rotation % 90 != 0) return null;
            boolean swap = rotation == 90 || rotation == 270;
            double scale = Math.min(1280.0 / Math.max(w, h), 720.0 / Math.min(w, h));
            if (scale >= 1 && rate <= 30) return null;
            scale = Math.min(1, scale);
            int width = (int) ((swap ? h : w) * scale) & ~1;
            int height = (int) ((swap ? w : h) * scale) & ~1;
            if (Math.min(width, height) < 64) return null;
            int fps = rate > 0 ? Math.min(30, rate) : 30;
            int bitrate = Math.max(400_000, (int) (width * height * fps * 0.1));
            return new Plan(width, height, fps, bitrate);
        }
    }

    private record Clip(int width, int height, int rotation, int fps, long duration) {}

    private static Clip inspect(Uri uri) throws IOException {
        MediaExtractor extractor = new MediaExtractor();
        try {
            extractor.setDataSource(ApplicationLoader.applicationContext, uri, null);
            for (int i = 0; i < extractor.getTrackCount(); i++) {
                MediaFormat f = extractor.getTrackFormat(i);
                String mime = f.getString(MediaFormat.KEY_MIME);
                if (mime == null || !mime.startsWith("video/")) continue;
                // Avoid changing HDR colours without tone mapping.
                int transfer = f.containsKey("color-transfer") ? f.getInteger("color-transfer") : 0;
                if (transfer == 6 || transfer == 7 || "video/dolby-vision".equals(mime)) return null;
                return new Clip(f.getInteger(MediaFormat.KEY_WIDTH), f.getInteger(MediaFormat.KEY_HEIGHT),
                        f.containsKey(MediaFormat.KEY_ROTATION) ? f.getInteger(MediaFormat.KEY_ROTATION) : 0,
                        f.containsKey(MediaFormat.KEY_FRAME_RATE) ? f.getInteger(MediaFormat.KEY_FRAME_RATE) : 0,
                        f.getLong(MediaFormat.KEY_DURATION));
            }
            return null;
        } finally {
            extractor.release();
        }
    }

    private Clip clip;
    private Plan plan;

    void probe(Consumer<Plan> offer) {
        worker.execute(() -> {
            if (cancelled) return;
            try {
                clip = inspect(source);
                if (clip == null || clip.duration <= 0) return;
                plan = Plan.forVideo(clip.width, clip.height, clip.rotation, clip.fps);
                if (plan != null) AndroidUtilities.runOnUIThread(() -> {
                    if (!cancelled) offer.accept(plan);
                });
            } catch (IOException | RuntimeException ignored) {
                // An unsupported provider must not prevent use of the original.
            }
        });
    }

    void start(IntConsumer progress, Consumer<Uri> done) {
        this.progress = progress;
        worker.execute(() -> {
            Uri result = convert();
            AndroidUtilities.runOnUIThread(() -> {
                if (cancelled) discard(result);
                else done.accept(result);
            });
        });
    }

    private Uri convert() {
        File output = null;
        try {
            if (cancelled) return null;
            File dir = directory();
            if (!dir.mkdirs() && !dir.isDirectory()) return null;
            if (!cleaned) {
                // Recover drafts interrupted by process death, including partial MP4s.
                File[] files = dir.listFiles();
                Uri saved = VideoWallpaper.lastVideo();
                if (files != null) for (File file : files) {
                    if (file.getName().matches("clip-[0-9]+[.]mp4") && !uri(file).equals(saved)) file.delete();
                }
                cleaned = true;
            }
            if (dir.getUsableSpace() < clip.duration / 1_000_000.0 * plan.bitrate / 6 + 16_777_216) return null;
            output = File.createTempFile("clip-", ".mp4", dir);
            VideoEditedInfo info = new VideoEditedInfo();
            info.muted = true;
            var params = MediaCodecVideoConvertor.ConvertVideoParams.of("", output, 0, clip.rotation, false,
                    clip.width, clip.height, plan.width, plan.height, plan.fps, plan.bitrate, 0,
                    -1, -1, -1, true, clip.duration, this, info);
            params.sourceUri = source;
            params.frameFilter = new WallpaperPlayback.FrameGate(plan.fps)::render;
            if (new MediaCodecVideoConvertor().convertVideo(params) || cancelled) return null;
            Uri result = uri(output);
            Clip check = inspect(result);
            if (check == null || check.width != plan.width || check.height != plan.height || check.duration <= 0
                    || Math.abs(check.duration - clip.duration) > Math.max(250_000, clip.duration / 100)) return null;
            output = null;
            return result;
        } catch (IOException | RuntimeException failed) {
            return null;
        } finally {
            if (output != null) output.delete();
        }
    }

    private static File directory() {
        return new File(ApplicationLoader.applicationContext.getFilesDir(), "media/wallpapers");
    }

    private static Uri uri(File file) {
        return FileProvider.getUriForFile(ApplicationLoader.applicationContext, ApplicationLoader.getApplicationId() + ".provider", file);
    }

    static boolean managed(Uri value) {
        return value != null && value.toString().startsWith("content://" + ApplicationLoader.getApplicationId()
                + ".provider/files-media/wallpapers/") && value.getLastPathSegment() != null
                && value.getLastPathSegment().matches("clip-[0-9]+[.]mp4")
                && value.getPathSegments().size() == 3;
    }

    static void discard(Uri value) {
        if (!managed(value)) return;
        worker.execute(() -> {
            if (!value.equals(VideoWallpaper.lastVideo())) new File(directory(), value.getLastPathSegment()).delete();
        });
    }

    void cancel() {
        cancelled = true;
    }

    @Override public boolean checkConversionCanceled() {
        return cancelled;
    }

    @Override public void didWriteData(long availableSize, float fraction) {
        int next = Math.min(99, (int) (fraction * 100));
        if (next <= percent || cancelled) return;
        percent = next;
        AndroidUtilities.runOnUIThread(() -> {
            if (!cancelled) progress.accept(next);
        });
    }
}
