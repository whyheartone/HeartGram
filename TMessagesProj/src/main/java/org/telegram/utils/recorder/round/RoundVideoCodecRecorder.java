package org.telegram.utils.recorder.round;

import app.heartgram.performance.Perf;

import android.media.AudioFormat;
import android.media.AudioRecord;
import android.media.audiofx.NoiseSuppressor;
import android.media.AudioTimestamp;
import android.media.MediaCodec;
import android.media.MediaCodecInfo;
import android.media.MediaFormat;
import android.media.MediaRecorder;
import android.os.Build;
import android.os.Bundle;
import android.os.Process;
import android.os.SystemClock;
import android.view.Surface;

import androidx.annotation.NonNull;

import org.telegram.utils.recorder.audio.AudioNoiseSuppressor;
import org.telegram.utils.recorder.audio.VoiceVocoder;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.util.ArrayList;
import java.util.concurrent.atomic.AtomicBoolean;

final class RoundVideoCodecRecorder implements RoundVideoGlProcessor.FrameTimingListener {
    interface ErrorListener {
        void onError(@NonNull Exception error);
    }

    private static final int AUDIO_SAMPLE_RATE = 48_000;
    private static final int AUDIO_BIT_RATE = 64_000;
    private static final int AUDIO_BYTES_PER_FRAME = 2;
    private static final int AUDIO_FRAMES_PER_INPUT = 1024;
    private static final int AUDIO_BYTES_PER_INPUT =
            AUDIO_FRAMES_PER_INPUT * AUDIO_BYTES_PER_FRAME;
    // RNNoise operates on 10 ms blocks. 1024 samples would zero-pad the last 64 on every read.
    private static final int NOISE_BLOCK_SAMPLES = AUDIO_SAMPLE_RATE / 100;
    private static final long CODEC_TIMEOUT_US = 10_000;
    private static final int TIMING_CAPACITY = 256;
    private static final int TIMING_LOG_INTERVAL = 30;
    private static final long WORKER_JOIN_TIMEOUT_MS = 5000;
    private static final long WORKER_ABANDON_TIMEOUT_MS = 1000;

    private final RoundVideoMp4Writer writer;
    private final long timelineOffsetUs;
    private final int outputWidth;
    private final int outputHeight;
    private final int videoBitrate;
    private final int videoFrameRate;
    private final RoundVideoDiagnostics diagnostics;
    private final ErrorListener errorListener;
    private final ErrorListener segmentRejectedListener;
    private final java.util.function.DoubleConsumer amplitudeListener;
    private long lastAmplitudeMs;
    private final AtomicBoolean errorReported = new AtomicBoolean();
    private final ArrayList<PendingAudioSample> pendingAudioSamples = new ArrayList<>();
    private final AudioTimestamp audioTimestamp = new AudioTimestamp();
    private final long[] submittedPtsUs = new long[TIMING_CAPACITY];
    private final long[] submittedTimeNs = new long[TIMING_CAPACITY];
    private volatile MediaCodec videoCodec;
    private MediaCodec audioCodec;
    private AudioRecord audioRecord;
    private NoiseSuppressor noiseSuppressor;
    private AudioNoiseSuppressor softwareSuppressor;
    private int slowNoiseFrames;
    private Surface videoInputSurface;
    private Thread videoDrainThread;
    private Thread audioThread;
    private Runnable audioReadyListener;
    private Runnable videoReadyListener;
    private volatile boolean stopping;
    private volatile boolean workersAbandoned;
    private volatile boolean segmentRejected;
    private boolean stopFinalizationStarted;
    private int runningWorkers;
    private boolean releaseAfterWorkers;
    private volatile long stopPresentationTimeUs = Long.MAX_VALUE;
    private volatile long submittedSequence;
    private boolean prepared;
    private boolean started;
    private long timeOriginNs;
    private long videoBytes;
    private long audioBytes;
    private int videoBuffers;
    private int audioBuffers;
    private int latencySamples;
    private long latencyTotalNs;
    private long latencyMaxNs;
    private int prependHeaderSize;
    private volatile long firstVideoPtsUs;
    private long lastVideoPtsUs;
    private long maximumVideoGapUs;
    private long firstAudioPtsUs;
    private long lastAudioPtsUs;
    private long lastKeyframePtsUs;
    private long maximumKeyframeIntervalUs;
    private int videoKeyframes;
    private int nonMonotonicVideoPts;
    private int nonMonotonicAudioPts;
    private int audioReadErrors;
    private int emptyAudioReads;
    private int droppedAudioBuffers;
    private int droppedAudioAfterStop;
    private int droppedVideoAfterStop;
    private boolean audioStartAligned;
    private long alignedAudioStartDeltaUs;

    RoundVideoCodecRecorder(
            @NonNull RoundVideoMp4Writer writer,
            long timelineOffsetUs,
            int outputWidth,
            int outputHeight,
            int videoBitrate,
            int videoFrameRate,
            @NonNull RoundVideoDiagnostics diagnostics,
            @NonNull ErrorListener errorListener,
            @NonNull ErrorListener segmentRejectedListener,
            @NonNull java.util.function.DoubleConsumer amplitudeListener
    ) {
        this.writer = writer;
        this.timelineOffsetUs = timelineOffsetUs;
        this.outputWidth = outputWidth;
        this.outputHeight = outputHeight;
        this.videoBitrate = videoBitrate;
        this.videoFrameRate = videoFrameRate;
        this.diagnostics = diagnostics;
        this.errorListener = errorListener;
        this.segmentRejectedListener = segmentRejectedListener;
        this.amplitudeListener = amplitudeListener;
    }

    @NonNull
    public synchronized Surface prepare() throws IOException {
        if (prepared) return videoInputSurface;
        resetStats();
        long startedNs = System.nanoTime();
        try {
            createVideoEncoder();
            createAudioEncoder();
            videoCodec.start();
            prepared = true;
            diagnostics.log("codecs prepared: video=" + videoCodec.getName()
                    + ", audio=" + audioCodec.getName()
                    + ", elapsedMs=" + elapsedMs(startedNs));
            return videoInputSurface;
        } catch (IOException | RuntimeException e) {
            release();
            throw e;
        }
    }

    synchronized void startRecording(
            @NonNull Runnable audioReadyListener,
            @NonNull Runnable videoReadyListener
    ) {
        if (started) return;
        if (!prepared) throw new IllegalStateException("Recorder is not prepared");
        try {
            audioCodec.start();
            audioRecord.startRecording();
            if (audioRecord.getRecordingState() != AudioRecord.RECORDSTATE_RECORDING) {
                throw new IllegalStateException("Unable to start AudioRecord");
            }
            timeOriginNs = SystemClock.elapsedRealtimeNanos();
            this.audioReadyListener = audioReadyListener;
            this.videoReadyListener = videoReadyListener;
            started = true;
            diagnostics.log("audio and video recording started: timeOriginNs=" + timeOriginNs
                    + ", timelineOffsetUs=" + timelineOffsetUs
                    + ", audioSessionId=" + audioRecord.getAudioSessionId());
            videoDrainThread = new Thread(this::drainVideo, "RoundVideoVideoEncoder");
            audioThread = new Thread(this::captureAndEncodeAudio, "RoundVideoAudioEncoder");
            runningWorkers = 2;
            videoDrainThread.start();
            audioThread.start();
        } catch (RuntimeException e) {
            release();
            throw e;
        }
    }

    synchronized boolean isStarted() { return started; }

    int getVideoFrameRate() { return videoFrameRate; }

    long getTimeOriginNs() { return timeOriginNs; }

    @Override
    public void onFrameSubmitted(long presentationTimeUs, long submittedNs) {
        long sequence = submittedSequence;
        int index = (int) (sequence % TIMING_CAPACITY);
        submittedPtsUs[index] = presentationTimeUs;
        submittedTimeNs[index] = submittedNs;
        submittedSequence = sequence + 1;
        notifyVideoReady();
    }

    void stop() {
        requestStop();
        synchronized (this) {
            if (!prepared || stopFinalizationStarted) return;
            if (!started) {
                release();
                return;
            }
            stopFinalizationStarted = true;
        }
        try {
            videoCodec.signalEndOfInputStream();
        } catch (IllegalStateException e) {
            diagnostics.error("video encoder EOS failed", e);
        }
        join(videoDrainThread, WORKER_JOIN_TIMEOUT_MS);
        join(audioThread, WORKER_JOIN_TIMEOUT_MS);
        logSummary();
        synchronized (this) {
            if (runningWorkers > 0) {
                workersAbandoned = true;
            }
        }
        if (workersAbandoned) {
            join(videoDrainThread, WORKER_ABANDON_TIMEOUT_MS);
            join(audioThread, WORKER_ABANDON_TIMEOUT_MS);
        }
        synchronized (this) {
            if (runningWorkers > 0) {
                // Releasing a codec that a worker is still calling into crashes natively.
                releaseAfterWorkers = true;
                diagnostics.log("codec release deferred until encoder threads exit: running="
                        + runningWorkers);
                return;
            }
        }
        release();
    }

    long requestStop() {
        AudioRecord record;
        long cutoffUs;
        synchronized (this) {
            if (!prepared || !started) return Long.MAX_VALUE;
            if (stopping) return stopPresentationTimeUs;
            stopping = true;
            cutoffUs = Math.max(0,
                    (SystemClock.elapsedRealtimeNanos() - timeOriginNs) / 1000L);
            stopPresentationTimeUs = cutoffUs;
            record = audioRecord;
        }
        try {
            if (record != null
                    && record.getRecordingState() == AudioRecord.RECORDSTATE_RECORDING) {
                record.stop();
            }
        } catch (IllegalStateException e) {
            diagnostics.error("AudioRecord stop failed", e);
        }
        diagnostics.log("recording stop boundary: presentationTimeUs=" + cutoffUs);
        return cutoffUs;
    }

    private void resetStats() {
        stopping = false;
        workersAbandoned = false;
        segmentRejected = false;
        stopFinalizationStarted = false;
        runningWorkers = 0;
        releaseAfterWorkers = false;
        stopPresentationTimeUs = Long.MAX_VALUE;
        timeOriginNs = 0;
        videoBytes = audioBytes = 0;
        videoBuffers = audioBuffers = 0;
        submittedSequence = 0;
        latencySamples = 0;
        latencyTotalNs = latencyMaxNs = 0;
        firstVideoPtsUs = lastVideoPtsUs = Long.MIN_VALUE;
        maximumVideoGapUs = 0;
        firstAudioPtsUs = lastAudioPtsUs = Long.MIN_VALUE;
        lastKeyframePtsUs = Long.MIN_VALUE;
        maximumKeyframeIntervalUs = 0;
        videoKeyframes = 0;
        nonMonotonicVideoPts = nonMonotonicAudioPts = 0;
        audioReadErrors = emptyAudioReads = 0;
        droppedAudioBuffers = 0;
        droppedAudioAfterStop = 0;
        droppedVideoAfterStop = 0;
        audioStartAligned = false;
        alignedAudioStartDeltaUs = Long.MIN_VALUE;
        audioReadyListener = null;
        videoReadyListener = null;
        pendingAudioSamples.clear();
    }

    /**
     * Returns the AVC encoder configuration used for recording. Trimming re-encodes with the same
     * configuration so the re-encoded frames share the recorded SPS/PPS.
     */
    @NonNull
    static MediaFormat createVideoEncoderFormat(int outputWidth, int outputHeight, int videoBitrate, int videoFrameRate) {
        MediaFormat format = MediaFormat.createVideoFormat(
                MediaFormat.MIMETYPE_VIDEO_AVC,
                outputWidth,
                outputHeight
        );
        format.setInteger(MediaFormat.KEY_COLOR_FORMAT, MediaCodecInfo.CodecCapabilities.COLOR_FormatSurface);
        format.setInteger(MediaFormat.KEY_BIT_RATE, videoBitrate);
        format.setInteger(MediaFormat.KEY_FRAME_RATE, videoFrameRate);
        format.setInteger(MediaFormat.KEY_I_FRAME_INTERVAL, 1);
        return format;
    }

    private static long supportedSizeKey = -1;
    private static boolean supportedSize;

    /** Whether the AVC encoder the recorder picks encodes {@code width} x {@code height} frames at {@code frameRate}.
     *  The answer is kept: asking means creating the encoder. */
    static synchronized boolean supportsSize(int width, int height, int frameRate) {
        final long key = (long) width << 48 | (long) height << 32 | frameRate;
        if (key == supportedSizeKey) {
            return supportedSize;
        }
        MediaCodec codec = null;
        try {
            codec = MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_VIDEO_AVC);
            final MediaCodecInfo.VideoCapabilities capabilities = codec.getCodecInfo()
                    .getCapabilitiesForType(MediaFormat.MIMETYPE_VIDEO_AVC)
                    .getVideoCapabilities();
            supportedSize = capabilities.isSizeSupported(width, height) && capabilities.areSizeAndRateSupported(width, height, frameRate);
            supportedSizeKey = key;
            return supportedSize;
        } catch (IOException | RuntimeException e) {
            return false;
        } finally {
            if (codec != null) {
                codec.release();
            }
        }
    }

    /** The next frames start a new group of pictures, so the frame's packing changes on a sync frame. */
    void requestSyncFrame() {
        final MediaCodec codec = videoCodec;
        if (codec == null) {
            return;
        }
        try {
            final Bundle parameters = new Bundle();
            parameters.putInt(MediaCodec.PARAMETER_KEY_REQUEST_SYNC_FRAME, 0);
            codec.setParameters(parameters);
        } catch (IllegalStateException ignore) {
        }
    }

    /** Returns the size of SPS/PPS an encoder prepends to sync frames, or zero. */
    static int getPrependedHeaderSize(@NonNull MediaFormat format) {
        if (!format.containsKey(MediaFormat.KEY_PREPEND_HEADER_TO_SYNC_FRAMES)
                || format.getInteger(MediaFormat.KEY_PREPEND_HEADER_TO_SYNC_FRAMES) != 1) {
            return 0;
        }
        ByteBuffer sps = format.getByteBuffer("csd-0");
        ByteBuffer pps = format.getByteBuffer("csd-1");
        return (sps == null ? 0 : sps.remaining()) + (pps == null ? 0 : pps.remaining());
    }

    private void createVideoEncoder() throws IOException {
        MediaFormat format = createVideoEncoderFormat(outputWidth, outputHeight, videoBitrate, videoFrameRate);
        videoCodec = MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_VIDEO_AVC);
        MediaCodecInfo.VideoCapabilities capabilities = videoCodec.getCodecInfo()
                .getCapabilitiesForType(MediaFormat.MIMETYPE_VIDEO_AVC)
                .getVideoCapabilities();
        if (!capabilities.isSizeSupported(outputWidth, outputHeight)
                || !capabilities.areSizeAndRateSupported(
                outputWidth,
                outputHeight,
                videoFrameRate
        )) {
            throw new IOException("Video encoder does not support "
                    + outputWidth + "x" + outputHeight + " at " + videoFrameRate + " fps");
        }
        diagnostics.log("video encoder configure: codec=" + videoCodec.getName()
                + ", format=" + format);
        videoCodec.configure(format, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE);
        videoInputSurface = videoCodec.createInputSurface();
    }

    private void createAudioEncoder() throws IOException {
        int minBufferSize = AudioRecord.getMinBufferSize(AUDIO_SAMPLE_RATE, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT);
        if (minBufferSize <= 0) throw new IllegalStateException("Unsupported audio recording configuration");
        int audioBufferSize = Math.max(minBufferSize * 4, 16_384);
        MediaFormat format = MediaFormat.createAudioFormat(MediaFormat.MIMETYPE_AUDIO_AAC, AUDIO_SAMPLE_RATE, 1);
        format.setInteger(MediaFormat.KEY_AAC_PROFILE, MediaCodecInfo.CodecProfileLevel.AACObjectLC);
        format.setInteger(MediaFormat.KEY_BIT_RATE, AUDIO_BIT_RATE);
        format.setInteger(MediaFormat.KEY_MAX_INPUT_SIZE, audioBufferSize);
        audioCodec = MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_AUDIO_AAC);
        diagnostics.log("audio encoder configure: codec=" + audioCodec.getName()
                + ", format=" + format
                + ", minBufferSize=" + minBufferSize
                + ", audioBufferSize=" + audioBufferSize);
        audioCodec.configure(format, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE);
        audioRecord = new AudioRecord(MediaRecorder.AudioSource.CAMCORDER, AUDIO_SAMPLE_RATE,
                AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT, audioBufferSize);
        if (audioRecord.getState() != AudioRecord.STATE_INITIALIZED) throw new IllegalStateException("Unable to initialize AudioRecord");
        if (app.exteraless.chats.ChatsConfig.roundNoiseSuppression.Bool()) {
            configureNoiseSuppression();
        }
    }

    private void configureNoiseSuppression() {
        try {
            int sessionId = audioRecord.getAudioSessionId();
            if (sessionId > 0 && NoiseSuppressor.isAvailable()) {
                noiseSuppressor = NoiseSuppressor.create(sessionId);
            }
            if (noiseSuppressor != null) {
                // Some CAMCORDER routes already have the effect enabled by the platform.
                if (!noiseSuppressor.getEnabled()) noiseSuppressor.setEnabled(true);
                if (noiseSuppressor.getEnabled()) {
                    diagnostics.log("round noise suppression: Android");
                    return;
                }
            }
        } catch (RuntimeException e) {
            diagnostics.error("Android noise suppression failed", e);
        }
        releaseNoiseSuppressor();
        // Reuse the voice recorder's bundled native filter only if the platform path failed.
        try {
            slowNoiseFrames = 0;
            softwareSuppressor = AudioNoiseSuppressor.create();
            diagnostics.log(softwareSuppressor == null
                    ? "round noise suppression unavailable" : "round noise suppression: RNNoise");
        } catch (RuntimeException | LinkageError e) {
            diagnostics.error("RNNoise unavailable; recording without added suppression", e);
        }
    }

    private int audioReadSize(int capacity) {
        if (softwareSuppressor != null) {
            int blockBytes = NOISE_BLOCK_SAMPLES * AUDIO_BYTES_PER_FRAME;
            int blocks = Math.min(2, capacity / blockBytes);
            if (blocks > 0) return blocks * blockBytes;
            diagnostics.log("RNNoise disabled: audio input smaller than 10 ms");
            releaseSoftwareSuppressor();
        }
        return Math.min(capacity, AUDIO_BYTES_PER_INPUT);
    }

    private void suppressNoise(ByteBuffer buffer, int frames) {
        if (softwareSuppressor == null) return;
        try {
            long start = System.nanoTime();
            if (frames % NOISE_BLOCK_SAMPLES != 0 || !softwareSuppressor.process(buffer, frames)) {
                diagnostics.log("RNNoise disabled: incomplete or invalid audio block");
            } else {
                // Stop optional work if it repeatedly consumes the entire capture budget.
                long budgetNs = frames * 1_000_000_000L / AUDIO_SAMPLE_RATE;
                slowNoiseFrames = System.nanoTime() - start > budgetNs ? slowNoiseFrames + 1 : 0;
                if (slowNoiseFrames < 3) return;
                diagnostics.log("RNNoise disabled: processing slower than real time");
            }
        } catch (RuntimeException | LinkageError e) {
            diagnostics.error("RNNoise processing failed", e);
        }
        releaseSoftwareSuppressor();
    }

    private void releaseSoftwareSuppressor() {
        if (softwareSuppressor == null) return;
        try {
            softwareSuppressor.recycle();
        } catch (RuntimeException | LinkageError e) {
            diagnostics.error("RNNoise release failed", e);
        } finally {
            softwareSuppressor = null;
        }
    }

    private void releaseNoiseSuppressor() {
        if (noiseSuppressor == null) return;
        try {
            noiseSuppressor.release();
        } catch (RuntimeException e) {
            diagnostics.error("round noise suppression release failed", e);
        } finally {
            noiseSuppressor = null;
        }
    }

    private void drainVideo() {
        MediaCodec.BufferInfo info = new MediaCodec.BufferInfo();
        try {
            boolean ended = false;
            while (!ended && !workersAbandoned) {
                int index = videoCodec.dequeueOutputBuffer(info, CODEC_TIMEOUT_US);
                if (index == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                    setTrackFormat(true, videoCodec.getOutputFormat());
                } else if (index >= 0) {
                    if (isMediaBuffer(info)) {
                        if (info.presentationTimeUs < stopPresentationTimeUs) {
                            videoBuffers++;
                            videoBytes += info.size;
                            recordSampleStats(true, info);
                            recordCodecLatency(info.presentationTimeUs);
                            writeSample(true, videoCodec.getOutputBuffer(index), info);
                        } else {
                            droppedVideoAfterStop++;
                        }
                    }
                    ended = (info.flags & MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0;
                    videoCodec.releaseOutputBuffer(index, false);
                }
            }
        } catch (RuntimeException e) {
            if (!stopping) reportError(e);
            else diagnostics.error("video drain failed while stopping", e);
        } finally {
            onWorkerExited();
        }
    }

    private void captureAndEncodeAudio() {
        Process.setThreadPriority(Process.THREAD_PRIORITY_AUDIO);
        MediaCodec.BufferInfo info = new MediaCodec.BufferInfo();
        long submittedFrames = 0;
        VoiceVocoder vocoder = null;
        var voiceMode = app.exteraless.chats.ChatsConfig.roundVocoder;
        long audioBasePtsUs = Long.MIN_VALUE;
        boolean inputEnded = false;
        boolean outputEnded = false;
        try {
            while (!outputEnded && !workersAbandoned) {
                outputEnded = drainAudioOutput(info, inputEnded ? CODEC_TIMEOUT_US : 0);
                if (outputEnded) break;
                // After input EOS, drain only. Another dequeue/queue can invalidate the codec.
                if (inputEnded) continue;
                int index = audioCodec.dequeueInputBuffer(CODEC_TIMEOUT_US);
                if (index < 0) continue;
                if (stopping) {
                    long ptsUs = audioBasePtsUs == Long.MIN_VALUE ? 0 : audioBasePtsUs + framesToDurationUs(submittedFrames);
                    audioCodec.queueInputBuffer(index, 0, 0, ptsUs, MediaCodec.BUFFER_FLAG_END_OF_STREAM);
                    inputEnded = true;
                    continue;
                }
                ByteBuffer buffer = audioCodec.getInputBuffer(index);
                if (buffer == null) {
                    audioCodec.queueInputBuffer(index, 0, 0, 0, 0);
                    continue;
                }
                buffer.clear();
                int bytesRead = audioRecord.read(
                        buffer,
                        audioReadSize(buffer.remaining())
                );
                if (bytesRead <= 0) {
                    if (bytesRead < 0) {
                        audioReadErrors++;
                        if (bytesRead == AudioRecord.ERROR_DEAD_OBJECT || audioReadErrors >= 3) {
                            throw new IllegalStateException("AudioRecord read failed: " + bytesRead);
                        }
                    } else {
                        emptyAudioReads++;
                    }
                    long ptsUs = audioBasePtsUs == Long.MIN_VALUE
                            ? 0
                            : audioBasePtsUs + framesToDurationUs(submittedFrames);
                    audioCodec.queueInputBuffer(index, 0, 0, ptsUs, 0);
                    continue;
                }
                int framesRead = bytesRead / AUDIO_BYTES_PER_FRAME;
                long amplitudeNow = SystemClock.elapsedRealtime();
                if (amplitudeNow - lastAmplitudeMs >= 70 && framesRead > 0) {
                    long sum = 0;
                    int count = 0;
                    for (int i = 0; i + 1 < bytesRead; i += 8) {
                        int sample = (short) ((buffer.get(i) & 0xff) | (buffer.get(i + 1) << 8));
                        sum += (long) sample * sample;
                        count++;
                    }
                    if (count > 0) amplitudeListener.accept(Math.sqrt((double) sum / count) / 2.0);
                    lastAmplitudeMs = amplitudeNow;
                }
                if (audioBasePtsUs == Long.MIN_VALUE) {
                    audioBasePtsUs = resolveAudioBasePtsUs(framesRead);
                    diagnostics.log("first audio input: basePtsUs=" + audioBasePtsUs
                            + ", frames=" + framesRead
                            + ", timestampSource="
                            + (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N
                            ? "AudioTimestamp" : "read completion"));
                }
                suppressNoise(buffer, framesRead);
                int mode;
                synchronized (voiceMode) { mode = voiceMode.Int(); }
                if (mode != 0) {
                    if (vocoder == null) vocoder = new VoiceVocoder();
                    vocoder.process(buffer, framesRead * AUDIO_BYTES_PER_FRAME, mode);
                } else {
                    vocoder = null;
                }
                long ptsUs = audioBasePtsUs + framesToDurationUs(submittedFrames);
                audioCodec.queueInputBuffer(index, 0, framesRead * AUDIO_BYTES_PER_FRAME, ptsUs, 0);
                submittedFrames += framesRead;
                notifyAudioReady();
            }
        } catch (RuntimeException e) {
            if (!stopping) reportError(e);
            else diagnostics.error("audio capture failed while stopping", e);
        } finally {
            onWorkerExited();
        }
    }

    private void onWorkerExited() {
        boolean release;
        synchronized (this) {
            runningWorkers--;
            release = releaseAfterWorkers && runningWorkers == 0;
            if (release) releaseAfterWorkers = false;
        }
        if (release) {
            diagnostics.log("deferred codec release: encoder threads exited");
            release();
        }
    }

    private boolean drainAudioOutput(MediaCodec.BufferInfo info, long timeoutUs) {
        boolean ended = false;
        int index = audioCodec.dequeueOutputBuffer(info, timeoutUs);
        while (index >= 0) {
            if (isMediaBuffer(info)) {
                writeOrBufferAudioSample(audioCodec.getOutputBuffer(index), info);
            }
            ended |= (info.flags & MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0;
            audioCodec.releaseOutputBuffer(index, false);
            index = audioCodec.dequeueOutputBuffer(info, 0);
        }
        if (index == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) setTrackFormat(false, audioCodec.getOutputFormat());
        if (ended && !audioStartAligned && firstVideoPtsUs != Long.MIN_VALUE) {
            flushPendingAudioSamples(firstVideoPtsUs, true);
        }
        return ended;
    }

    private void notifyAudioReady() {
        Runnable listener;
        synchronized (this) {
            if (audioReadyListener == null || stopping) return;
            listener = audioReadyListener;
            audioReadyListener = null;
        }
        diagnostics.log("audio capture ready; waiting for common A/V start frame");
        listener.run();
    }

    private void notifyVideoReady() {
        Runnable listener;
        synchronized (this) {
            if (videoReadyListener == null || stopping) return;
            listener = videoReadyListener;
            videoReadyListener = null;
        }
        diagnostics.log("first synchronized video frame submitted");
        listener.run();
    }

    private long resolveAudioBasePtsUs(int firstFramesRead) {
        long readCompletionBaseUs = Math.max(
                0,
                (SystemClock.elapsedRealtimeNanos() - timeOriginNs) / 1000L
                        - framesToDurationUs(firstFramesRead)
        );
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N
                && audioRecord.getTimestamp(
                audioTimestamp,
                AudioTimestamp.TIMEBASE_BOOTTIME
        ) == AudioRecord.SUCCESS) {
            long timestampBaseUs = Math.max(
                    0,
                    (audioTimestamp.nanoTime - timeOriginNs) / 1000L
                            - framesToDurationUs(audioTimestamp.framePosition)
            );
            diagnostics.log("audio timestamp alignment: framePosition="
                    + audioTimestamp.framePosition
                    + ", timestampDeltaUs="
                    + (audioTimestamp.nanoTime - timeOriginNs) / 1000L
                    + ", timestampBaseUs=" + timestampBaseUs
                    + ", readCompletionBaseUs=" + readCompletionBaseUs);
            return timestampBaseUs;
        }
        diagnostics.log("audio timestamp unavailable: readCompletionBaseUs="
                + readCompletionBaseUs);
        return readCompletionBaseUs;
    }

    private void writeOrBufferAudioSample(ByteBuffer source, MediaCodec.BufferInfo info) {
        if (source == null || segmentRejected) return;
        if (info.presentationTimeUs >= stopPresentationTimeUs) {
            droppedAudioBuffers++;
            droppedAudioAfterStop++;
            return;
        }
        if (audioStartAligned) {
            writeAudioSample(source, info);
            return;
        }
        bufferAudioSample(source, info);
        long videoStartUs = firstVideoPtsUs;
        if (videoStartUs != Long.MIN_VALUE && info.presentationTimeUs >= videoStartUs) {
            flushPendingAudioSamples(videoStartUs, false);
        }
    }

    private void bufferAudioSample(ByteBuffer source, MediaCodec.BufferInfo info) {
        ByteBuffer copy = ByteBuffer.allocateDirect(info.size);
        int oldPosition = source.position();
        int oldLimit = source.limit();
        try {
            source.position(info.offset);
            source.limit(info.offset + info.size);
            copy.put(source).flip();
        } finally {
            source.limit(oldLimit);
            source.position(oldPosition);
        }
        MediaCodec.BufferInfo copyInfo = new MediaCodec.BufferInfo();
        copyInfo.set(0, info.size, info.presentationTimeUs, info.flags);
        pendingAudioSamples.add(new PendingAudioSample(copy, copyInfo));
    }

    private void flushPendingAudioSamples(long videoStartUs, boolean force) {
        if (pendingAudioSamples.isEmpty()) return;
        int nextIndex = -1;
        for (int i = 0; i < pendingAudioSamples.size(); i++) {
            if (pendingAudioSamples.get(i).info.presentationTimeUs >= videoStartUs) {
                nextIndex = i;
                break;
            }
        }
        if (nextIndex < 0) {
            if (!force) return;
            nextIndex = pendingAudioSamples.size() - 1;
        } else if (nextIndex > 0) {
            long previousDelta = videoStartUs
                    - pendingAudioSamples.get(nextIndex - 1).info.presentationTimeUs;
            long nextDelta = pendingAudioSamples.get(nextIndex).info.presentationTimeUs
                    - videoStartUs;
            if (previousDelta <= nextDelta) nextIndex--;
        }
        for (int i = 0; i < nextIndex; i++) {
            droppedAudioBuffers++;
        }
        PendingAudioSample first = pendingAudioSamples.get(nextIndex);
        alignedAudioStartDeltaUs = first.info.presentationTimeUs - videoStartUs;
        for (int i = nextIndex; i < pendingAudioSamples.size(); i++) {
            PendingAudioSample sample = pendingAudioSamples.get(i);
            writeAudioSample(sample.data, sample.info);
        }
        pendingAudioSamples.clear();
        audioStartAligned = true;
        diagnostics.log("A/V start aligned: videoPtsUs=" + videoStartUs
                + ", audioPtsUs=" + first.info.presentationTimeUs
                + ", deltaUs=" + alignedAudioStartDeltaUs);
    }

    private void writeAudioSample(ByteBuffer source, MediaCodec.BufferInfo info) {
        audioBuffers++;
        audioBytes += info.size;
        recordSampleStats(false, info);
        writeSample(false, source, info);
    }

    private void setTrackFormat(boolean video, MediaFormat format) {
        try {
            if (video) {
                prependHeaderSize = getPrependedHeaderSize(format);
                writer.setEncoderFrameRate(videoFrameRate);
            }
            diagnostics.log((video ? "video" : "audio") + " output format: " + format);
            writer.setTrackFormat(video, format);
        } catch (RoundVideoMp4Writer.CodecConfigurationChangedException e) {
            rejectSegment(e);
        } catch (IOException e) {
            throw new IllegalStateException(e);
        }
    }

    /**
     * Drops this segment when its encoder output cannot be appended to the earlier segments.
     * The samples already written stay valid, so the recording degrades to what was kept.
     */
    private void rejectSegment(@NonNull Exception error) {
        if (segmentRejected) return;
        segmentRejected = true;
        diagnostics.error("recording segment rejected; earlier segments are kept", error);
        segmentRejectedListener.onError(error);
    }

    private void writeSample(boolean video, ByteBuffer source, MediaCodec.BufferInfo sourceInfo) {
        if (source == null || segmentRejected) return;
        try {
            if (video
                    && prependHeaderSize > 0
                    && (sourceInfo.flags & MediaCodec.BUFFER_FLAG_KEY_FRAME) != 0
                    && sourceInfo.size > prependHeaderSize) {
                sourceInfo.offset += prependHeaderSize;
                sourceInfo.size -= prependHeaderSize;
            }
            writer.writeSample(video, source, sourceInfo, timelineOffsetUs);
        } catch (IOException e) {
            throw new IllegalStateException(e);
        }
    }

    private void reportError(@NonNull Exception error) {
        diagnostics.error("codec error" + codecDiagnostic(error), error);
        if (errorReported.compareAndSet(false, true)) errorListener.onError(error);
    }

    private void recordCodecLatency(long ptsUs) {
        long sequence = submittedSequence;
        long first = Math.max(0, sequence - TIMING_CAPACITY);
        for (long i = sequence - 1; i >= first; i--) {
            int index = (int) (i % TIMING_CAPACITY);
            if (submittedPtsUs[index] != ptsUs) continue;
            long latencyNs = System.nanoTime() - submittedTimeNs[index];
            Perf.ROUND_CODEC_LATENCY.recordWall(latencyNs);
            latencySamples++;
            latencyTotalNs += latencyNs;
            latencyMaxNs = Math.max(latencyMaxNs, latencyNs);
            if (latencySamples % TIMING_LOG_INTERVAL == 0) {
                diagnostics.log("codec latency: average="
                        + latencyTotalNs / (float) latencySamples / 1_000_000f
                        + " ms, max=" + latencyMaxNs / 1_000_000f + " ms");
            }
            return;
        }
    }

    private void recordSampleStats(boolean video, @NonNull MediaCodec.BufferInfo info) {
        long ptsUs = info.presentationTimeUs;
        if (video) {
            if (firstVideoPtsUs == Long.MIN_VALUE) firstVideoPtsUs = ptsUs;
            if (lastVideoPtsUs != Long.MIN_VALUE) {
                if (ptsUs < lastVideoPtsUs) nonMonotonicVideoPts++;
                else maximumVideoGapUs = Math.max(maximumVideoGapUs, ptsUs - lastVideoPtsUs);
            }
            lastVideoPtsUs = Math.max(lastVideoPtsUs, ptsUs);
            if ((info.flags & MediaCodec.BUFFER_FLAG_KEY_FRAME) != 0) {
                videoKeyframes++;
                if (lastKeyframePtsUs != Long.MIN_VALUE) {
                    maximumKeyframeIntervalUs = Math.max(
                            maximumKeyframeIntervalUs,
                            ptsUs - lastKeyframePtsUs
                    );
                }
                lastKeyframePtsUs = ptsUs;
            }
        } else {
            if (firstAudioPtsUs == Long.MIN_VALUE) firstAudioPtsUs = ptsUs;
            if (lastAudioPtsUs != Long.MIN_VALUE && ptsUs < lastAudioPtsUs) {
                nonMonotonicAudioPts++;
            }
            lastAudioPtsUs = Math.max(lastAudioPtsUs, ptsUs);
        }
    }

    private void logSummary() {
        long startDeltaUs = hasAudioVideoPts() ? firstAudioPtsUs - firstVideoPtsUs : Long.MIN_VALUE;
        long endDeltaUs = hasAudioVideoPts() ? lastAudioPtsUs - lastVideoPtsUs : Long.MIN_VALUE;
        long videoDurationUs = durationUs(firstVideoPtsUs, lastVideoPtsUs);
        Perf.roundEncoded(outputWidth, outputHeight, videoFrameRate, videoBitrate,
                videoBuffers, videoBytes, videoDurationUs, maximumVideoGapUs);
        long audioDurationUs = durationUs(firstAudioPtsUs, lastAudioPtsUs);
        diagnostics.log("codec summary: videoBuffers=" + videoBuffers
                + ", videoBytes=" + videoBytes
                + ", videoPts=" + ptsRange(firstVideoPtsUs, lastVideoPtsUs)
                + ", actualVideoBitrate=" + bitrate(videoBytes, videoDurationUs)
                + ", keyframes=" + videoKeyframes
                + ", maxKeyframeIntervalUs=" + maximumKeyframeIntervalUs
                + ", nonMonotonicVideoPts=" + nonMonotonicVideoPts
                + ", audioBuffers=" + audioBuffers
                + ", audioBytes=" + audioBytes
                + ", audioPts=" + ptsRange(firstAudioPtsUs, lastAudioPtsUs)
                + ", actualAudioBitrate=" + bitrate(audioBytes, audioDurationUs)
                + ", nonMonotonicAudioPts=" + nonMonotonicAudioPts
                + ", avStartDeltaUs=" + optionalValue(startDeltaUs)
                + ", avEndDeltaUs=" + optionalValue(endDeltaUs)
                + ", audioReadErrors=" + audioReadErrors
                + ", emptyAudioReads=" + emptyAudioReads
                + ", droppedAudioBuffers=" + droppedAudioBuffers
                + ", droppedAudioAfterStop=" + droppedAudioAfterStop
                + ", droppedVideoAfterStop=" + droppedVideoAfterStop
                + ", stopPresentationTimeUs="
                + (stopPresentationTimeUs == Long.MAX_VALUE
                ? "n/a" : stopPresentationTimeUs)
                + ", alignedAudioStartDeltaUs="
                + optionalValue(alignedAudioStartDeltaUs)
                + ", codecLatencyAvgMs="
                + (latencySamples == 0 ? "n/a"
                : latencyTotalNs / (float) latencySamples / 1_000_000f)
                + ", codecLatencyMaxMs=" + latencyMaxNs / 1_000_000f);
    }

    private boolean hasAudioVideoPts() {
        return firstVideoPtsUs != Long.MIN_VALUE
                && lastVideoPtsUs != Long.MIN_VALUE
                && firstAudioPtsUs != Long.MIN_VALUE
                && lastAudioPtsUs != Long.MIN_VALUE;
    }

    @NonNull
    private static String ptsRange(long firstPtsUs, long lastPtsUs) {
        return firstPtsUs == Long.MIN_VALUE ? "n/a" : firstPtsUs + ".." + lastPtsUs;
    }

    @NonNull
    private static String optionalValue(long value) {
        return value == Long.MIN_VALUE ? "n/a" : String.valueOf(value);
    }

    private static long durationUs(long firstPtsUs, long lastPtsUs) {
        return firstPtsUs == Long.MIN_VALUE || lastPtsUs <= firstPtsUs
                ? 0
                : lastPtsUs - firstPtsUs;
    }

    @NonNull
    private static String bitrate(long bytes, long durationUs) {
        return durationUs <= 0 ? "n/a" : String.valueOf(bytes * 8_000_000L / durationUs);
    }

    @NonNull
    private static String codecDiagnostic(@NonNull Exception error) {
        if (error instanceof MediaCodec.CodecException) {
            MediaCodec.CodecException codecError = (MediaCodec.CodecException) error;
            return ": diagnostic=" + codecError.getDiagnosticInfo()
                    + ", recoverable=" + codecError.isRecoverable()
                    + ", transient=" + codecError.isTransient();
        }
        return "";
    }

    private static long elapsedMs(long startedNs) {
        return (System.nanoTime() - startedNs) / 1_000_000L;
    }

    private void release() {
        prepared = false;
        started = false;
        audioReadyListener = null;
        videoReadyListener = null;
        releaseNoiseSuppressor();
        releaseSoftwareSuppressor();
        if (audioRecord != null) { audioRecord.release(); audioRecord = null; }
        if (videoInputSurface != null) { videoInputSurface.release(); videoInputSurface = null; }
        releaseCodec(videoCodec);
        releaseCodec(audioCodec);
        videoCodec = audioCodec = null;
        videoDrainThread = audioThread = null;
    }

    private static long framesToDurationUs(long frames) { return frames * 1_000_000L / AUDIO_SAMPLE_RATE; }
    private static boolean isMediaBuffer(MediaCodec.BufferInfo info) { return info.size > 0 && (info.flags & MediaCodec.BUFFER_FLAG_CODEC_CONFIG) == 0; }

    private static void releaseCodec(MediaCodec codec) {
        if (codec == null) return;
        try { codec.stop(); } catch (IllegalStateException ignore) {}
        codec.release();
    }

    private void join(Thread thread, long timeoutMs) {
        if (thread == null) return;
        try {
            thread.join(timeoutMs);
            if (thread.isAlive()) diagnostics.log("encoder thread did not stop: " + thread.getName());
        } catch (InterruptedException e) { Thread.currentThread().interrupt(); }
    }

    private static final class PendingAudioSample {
        final ByteBuffer data;
        final MediaCodec.BufferInfo info;

        PendingAudioSample(ByteBuffer data, MediaCodec.BufferInfo info) {
            this.data = data;
            this.info = info;
        }
    }

}
