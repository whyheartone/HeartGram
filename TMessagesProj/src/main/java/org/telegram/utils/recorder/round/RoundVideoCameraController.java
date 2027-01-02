package org.telegram.utils.recorder.round;

import app.heartgram.performance.Perf;

import android.Manifest;
import android.annotation.SuppressLint;
import android.content.Context;
import android.content.pm.PackageManager;
import android.graphics.Bitmap;
import android.graphics.Matrix;
import android.graphics.Rect;
import android.graphics.SurfaceTexture;
import android.hardware.camera2.CameraAccessException;
import android.hardware.camera2.CameraCaptureSession;
import android.hardware.camera2.CameraCharacteristics;
import android.hardware.camera2.CameraDevice;
import android.hardware.camera2.CameraManager;
import android.hardware.camera2.CaptureRequest;
import android.hardware.camera2.CaptureResult;
import android.hardware.camera2.TotalCaptureResult;
import android.hardware.camera2.params.StreamConfigurationMap;
import android.os.Build;
import android.os.Handler;
import android.os.HandlerThread;
import android.os.Looper;
import android.os.SystemClock;
import android.util.Range;
import android.util.Size;
import android.view.Display;
import android.view.Surface;
import android.view.TextureView;
import android.view.View;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.camera.core.SurfaceRequest;
import androidx.camera.core.ZoomState;
import androidx.core.content.ContextCompat;

import org.telegram.messenger.AndroidUtilities;

import java.io.IOException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Locale;
import java.util.Set;

import app.exteraless.camera.CameraLensStops;
import app.exteraless.camera.CameraXSession;
import app.exteraless.camera.RoundStabilization;
import app.exteraless.chats.ChatsConfig;
import org.telegram.ui.Stories.recorder.DualCameraView;

final class RoundVideoCameraController {

    interface Callback {
        void onConfigured(@NonNull CameraInfo info, boolean cameraSwitch);

        void onRecordingStarted();
        void onAudioAmplitude(double amplitude);

        void onCameraSwitchStarted(@NonNull RoundVideoSession.CameraFacing facing);

        void onCameraSwitchFirstFrame();

        default void onLivePreviewFirstFrame() {}

        /** A small encoded frame at the given recording-timeline time; called on the GL thread. */
        default void onKeyframe(long timelineUs, @NonNull Bitmap bitmap) {}

        void onRecordingStopped();

        /** The active segment cannot continue, but the samples written so far stay valid. */
        void onSegmentInterrupted(@NonNull Exception error);

        void onError(@NonNull Exception error);
    }

    static final class CameraInfo {
        final String cameraId;
        final RoundVideoSession.CameraFacing facing;
        final RoundVideoSession.CameraResolution cameraResolution;
        final RoundVideoSession.FrameRate frameRate;
        final Size recordingSize;
        final float minimumZoomRatio;
        final float maximumZoomRatio;
        final boolean torchAvailable;

        CameraInfo(
                String cameraId,
                RoundVideoSession.CameraFacing facing,
                RoundVideoSession.CameraResolution cameraResolution,
                RoundVideoSession.FrameRate frameRate,
                Size recordingSize,
                float minimumZoomRatio,
                float maximumZoomRatio,
                boolean torchAvailable
        ) {
            this.cameraId = cameraId;
            this.facing = facing;
            this.cameraResolution = cameraResolution;
            this.frameRate = frameRate;
            this.recordingSize = recordingSize;
            this.minimumZoomRatio = minimumZoomRatio;
            this.maximumZoomRatio = maximumZoomRatio;
            this.torchAvailable = torchAvailable;
        }
    }

    /** What the controller does after the devices it is closing are gone. */
    private enum AfterClose {
        NONE,
        /** Open the camera for {@link #requestedFacing} again (sequential switch, recovery). */
        REOPEN,
        /** Create the single-camera session on the still open active device. */
        RETRY_SESSION,
        /** Continue a camera switch sequentially after a dual-active fallback. */
        CONTINUE_SWITCH,
        /** Submit the active repeating request (zoom) once the standby camera is gone. */
        APPLY_REQUEST
    }

    private static final class CameraSelection {
        final String id;
        final RoundVideoSession.CameraFacing facing;
        final CameraCharacteristics characteristics;
        final Size recordingSize;
        final int sourceCropSize;
        final RoundVideoSession.CameraResolution cameraResolution;
        final RoundVideoSession.FrameRate frameRate;
        final Range<Integer> fpsRange;
        final OutputPair regularFallbackPair;
        final float minimumZoomRatio;
        final float maximumZoomRatio;

        CameraSelection(
                String id,
                RoundVideoSession.CameraFacing facing,
                CameraCharacteristics characteristics,
                Size recordingSize,
                int sourceCropSize,
                RoundVideoSession.CameraResolution cameraResolution,
                RoundVideoSession.FrameRate frameRate,
                Range<Integer> fpsRange,
                OutputPair regularFallbackPair,
                float minimumZoomRatio,
                float maximumZoomRatio
        ) {
            this.id = id;
            this.facing = facing;
            this.characteristics = characteristics;
            this.recordingSize = recordingSize;
            this.sourceCropSize = sourceCropSize;
            this.cameraResolution = cameraResolution;
            this.frameRate = frameRate;
            this.fpsRange = fpsRange;
            this.regularFallbackPair = regularFallbackPair;
            this.minimumZoomRatio = minimumZoomRatio;
            this.maximumZoomRatio = maximumZoomRatio;
        }
    }

    /** The shape's edge is cut in the preview frames: at the screen's resolution it stays smooth. */
    private static final int PREVIEW_SHORT_SIDE = 1080;
    private static final int MAXIMUM_SOURCE_SHORT_SIDE = 1088;
    private static final int MAXIMUM_SOURCE_LONG_SIDE = 1920;
    private static final int MAXIMUM_CROP_OVERSIZE_PERCENT = 15;
    private static final float MAXIMUM_UI_ZOOM_RATIO = 10f;
    private static final long FRAME_METRICS_PERIOD_NS = 5_000_000_000L;
    private static final long FRAME_GAP_WARNING_NS = 50_000_000L;
    private static final long FRAME_GAP_SEVERE_NS = 100_000_000L;
    private static final int TORCH_VERIFICATION_RETRY_FRAME = 3;
    private static final int TORCH_VERIFICATION_FAILURE_FRAME = 6;
    private static final long COMMON_START_TIMEOUT_MS = 3_000L;
    private static final long CAMERA_X_START_TIMEOUT_MS = 8_000L;
    private static final long FIRST_FRAME_TIMEOUT_MS = 2_000L;

    private final Context context;
    private final CameraManager cameraManager;
    private final TextureView previewView;
    private final RoundVideoSession.OutputResolution outputResolution;
    private final int outputSize;
    private final int videoBitrate;
    private final RoundVideoSession.CameraResolution requestedCameraResolution;
    private final RoundVideoSession.FrameRate requestedFrameRate;
    private final boolean compositionEnabled;
    private final RoundVideoDiagnostics diagnostics;
    private final Callback callback;
    private final Rect zoomCropRect = new Rect();
    private final boolean useCameraX;
    private final Handler mainHandler = new Handler(Looper.getMainLooper());

    // The generation belongs to the camera thread. The CameraX lifecycle belongs to the main thread.
    private volatile int cameraXGeneration;
    private CameraXSession cameraXSession;
    private int cameraXBoundGeneration;
    private boolean cameraXOpening;
    private boolean cameraXConfigured;
    private boolean cameraXUseSeparateUltrawide;
    private boolean cameraXSeparateUltrawideUnavailable;
    private float cameraXPendingZoomRatio = Float.NaN;
    private float lastRearRatio = 1f;
    private long returnedToMainAt;
    private boolean retriedMainLens;
    private CameraXInput cameraXActiveInput;
    private CameraXInput cameraXStandbyInput;
    private SurfaceRequest cameraXPendingStandby;

    private record CameraXInput(RoundVideoSession.CameraFacing facing, String id, Size size,
                                float minZoom, float maxZoom, int fps, float separateUltrawide,
                                boolean ultrawideActive, float mainMaxZoom) {}

    private HandlerThread cameraThread;
    private volatile Handler cameraHandler;
    private String cameraId;
    private CameraCharacteristics characteristics;
    private volatile Size recordingSize;
    private volatile int sourceCropSize;
    private Surface previewSurface;
    private Surface recordingSurface;
    private Surface secondaryRecordingSurface;
    private volatile RoundVideoGlProcessor glProcessor;
    private RoundVideoCodecRecorder recorder;
    private RoundVideoCodecRecorder commonStartRecorder;
    private CameraDevice cameraDevice;
    private CameraCaptureSession captureSession;
    private CameraCaptureSession warmCaptureSession;
    private CaptureRequest.Builder repeatingBuilder;
    private CaptureRequest.Builder warmRepeatingBuilder;
    private RoundVideoMp4Writer writer;
    private volatile RoundVideoSession.CameraFacing requestedFacing;
    private RoundVideoSession.CameraFacing activeFacing;
    private RoundVideoSession.CameraFacing selectedFacing;
    private RoundVideoSession.CameraResolution activeCameraResolution;
    private RoundVideoSession.FrameRate activeFrameRate;
    private Range<Integer> activeFpsRange;
    private OutputPair regularFallbackPair;
    private long timelineOffsetUs;
    private volatile float zoomProgress;
    private volatile RoundExposure exposure = RoundExposure.NONE;
    private volatile int exposureIndex;
    private RoundVideoSession.CameraFacing zoomFacing;
    private float minimumZoomRatio = 1f;
    private float maximumZoomRatio = 1f;
    private boolean torchEnabled;
    private boolean standbyTorchEnabled;
    private boolean torchVerificationPending;
    private int torchVerificationFrames;
    private int torchVerificationRetries;
    private int requestGeneration;
    private int torchVerificationGeneration;
    private volatile boolean active;
    private boolean switchingCamera;
    private boolean notifySwitchCompletion;
    private volatile boolean stopping;
    private volatile boolean previewTransformEnabled;
    private boolean frontConfigurationLogged;
    private boolean backConfigurationLogged;
    private boolean frameRateFallbackAttempted;
    /** The GL processor reported the segment's first active camera frame; set on the GL thread. */
    private volatile boolean firstFrameReceived;
    private boolean firstFrameRecoveryAttempted;
    private boolean force30Fps;
    private int encoderFrameRate;
    private CameraSelection frontSelection;
    private CameraSelection backSelection;
    /** Both cameras of the session form an advertised concurrent pair; kept across segments. */
    private boolean dualPairSupported;
    /** Dual-active was given up for this session after a failure; never retried. */
    private volatile boolean dualDisabled;
    /** The current segment streams both cameras, so a switch only swaps roles. */
    private volatile boolean dualActiveMode;
    /** Dual-active ended for a zoom: the device has it, this session gave it up by the user's choice. */
    private volatile boolean dualEndedByZoom;
    private boolean activeDualSessionConfigured;
    private boolean warmDualSessionConfigured;
    private boolean activeInputSecondary;
    private CameraDevice warmCameraDevice;
    private CameraSelection warmCameraSelection;
    private RoundVideoSession.CameraFacing pendingWarmSwitchFacing;
    /**
     * Every device handed to the controller by a current open request, until its onClosed.
     * Closing goes through {@link #closeDevice}, so no role field can leak a device.
     */
    private final ArrayList<CameraDevice> ownedDevices = new ArrayList<>();
    /** Owned devices whose close() was issued; their callbacks are ignored until onClosed. */
    private final ArrayList<CameraDevice> closingDevices = new ArrayList<>();
    /** Continuation run once every closing device has reported onClosed. */
    private AfterClose afterClose = AfterClose.NONE;
    /** Set on the main thread by {@link #release()}; the controller is not reusable after it. */
    private volatile boolean released;
    /** The main and warm open requests whose result may still be adopted; camera thread only. */
    private OpenRequest mainOpenRequest;
    private OpenRequest warmOpenRequest;
    /** Open requests without a first result yet; camera thread only. */
    private int unsettledOpenRequests;
    /** Camera thread to quit once {@link #unsettledOpenRequests} drops to zero after release. */
    private HandlerThread quitWhenOpensSettle;
    private long warmCameraOpenRequestedNs;
    private long cameraCloseRequestedNs;
    private long switchSelectionStartedNs;
    /** Display rotation the GL processor currently compensates; camera thread only. */
    private int appliedDisplayRotation;
    private long segmentStartedNs;
    private long cameraOpenRequestedNs;
    private long captureSessionRequestedNs;
    private long cameraSwitchStartedNs;
    private long previewFpsStartedNs;
    private long previewFrames;
    private long previewLastCallbackNs;
    private long previewLastTimestampNs;
    private long previewIntervalCount;
    private long previewIntervalTotalNs;
    private double previewIntervalSquaredTotalNs;
    private long previewIntervalMinimumNs;
    private long previewIntervalMaximumNs;
    private long previewGapsOver50Ms;
    private long previewGapsOver100Ms;
    private long previewTimestampFrames;
    private long previewTimestampFirstNs;
    private long previewTimestampLastNs;
    private long previewTimestampNonMonotonic;
    private long captureFpsFirstTimestampNs;
    private long captureFpsLastTimestampNs;
    private long captureFrames;
    private long captureLastCallbackNs;
    private long captureSensorIntervalCount;
    private long captureSensorIntervalTotalNs;
    private double captureSensorIntervalSquaredTotalNs;
    private long captureSensorIntervalMinimumNs;
    private long captureSensorIntervalMaximumNs;
    private long captureSensorGapsOver50Ms;
    private long captureSensorGapsOver100Ms;
    private long captureCallbackIntervalCount;
    private long captureCallbackIntervalTotalNs;
    private long captureCallbackIntervalMaximumNs;

    private final View.OnLayoutChangeListener layoutChangeListener = (
            view, left, top, right, bottom, oldLeft, oldTop, oldRight, oldBottom
    ) -> updatePreviewTransform();

    private final Runnable cameraXStartTimeout = () -> {
        if (active && !stopping) onCameraXError(new IOException("Timed out waiting for CameraX frames"));
    };
    private final Runnable applyCameraXZoom = this::applyCameraXZoomOnMainThread;

    private final Runnable commonStartTimeoutRunnable = () -> {
        RoundVideoCodecRecorder pendingRecorder = commonStartRecorder;
        if (!active || stopping || pendingRecorder == null || recorder != pendingRecorder) return;
        commonStartRecorder = null;
        reportError(new IllegalStateException(
                "Timed out waiting for synchronized audio and video start"
        ));
    };

    private final Runnable firstFrameTimeoutRunnable = this::onFirstFrameTimeout;

    /**
     * Some HALs (OnePlus) occasionally stream only the standby camera of a concurrent pair, so
     * the active one never delivers a frame and the recording cannot start. The camera is then
     * reopened alone once.
     */
    private void onFirstFrameTimeout() {
        if (!active || stopping || firstFrameReceived || captureSession == null) return;
        diagnostics.log("active camera first frame timeout: dualActive=" + dualActiveMode
                + ", captureFrames=" + captureFrames
                + ", retried=" + firstFrameRecoveryAttempted
                + ", segmentElapsedMs=" + elapsedMs(segmentStartedNs));
        if (firstFrameRecoveryAttempted) {
            reportError(new IllegalStateException("The camera delivered no frames"));
            return;
        }
        firstFrameRecoveryAttempted = true;
        if (dualActiveMode) {
            fallbackFromDualMode("active camera delivered no frames", null, false);
        } else {
            closeAllAndReopen("active camera delivered no frames", null);
        }
    }

    RoundVideoCameraController(
            @NonNull Context context,
            @NonNull TextureView previewView,
            @NonNull RoundVideoSession.OutputResolution outputResolution,
            int videoBitrate,
            @NonNull RoundVideoSession.CameraResolution cameraResolution,
            @NonNull RoundVideoSession.FrameRate frameRate,
            boolean compositionEnabled,
            @NonNull RoundVideoDiagnostics diagnostics,
            @NonNull Callback callback
    ) {
        this.context = context.getApplicationContext();
        this.cameraManager = (CameraManager) context.getSystemService(Context.CAMERA_SERVICE);
        this.previewView = previewView;
        this.outputResolution = outputResolution;
        this.outputSize = outputResolution.getSize();
        this.videoBitrate = videoBitrate;
        this.requestedCameraResolution = cameraResolution;
        this.requestedFrameRate = frameRate;
        this.compositionEnabled = compositionEnabled;
        this.diagnostics = diagnostics;
        this.callback = callback;
        this.useCameraX = ChatsConfig.cameraType() == ChatsConfig.CAMERA_TYPE_CAMERA_X;
        previewView.addOnLayoutChangeListener(layoutChangeListener);
    }

    void startSegment(
            @NonNull RoundVideoMp4Writer writer,
            long timelineOffsetUs,
            @NonNull RoundVideoSession.CameraFacing facing
    ) {
        if (released) {
            diagnostics.log("camera segment start ignored: controller released");
            return;
        }
        ensureThread();
        this.writer = writer;
        this.timelineOffsetUs = timelineOffsetUs;
        requestedFacing = facing;
        active = true;
        stopping = false;
        frameRateFallbackAttempted = false;
        retriedMainLens = false;
        firstFrameReceived = false;
        firstFrameRecoveryAttempted = false;
        commonStartRecorder = null;
        previewTransformEnabled = true;
        segmentStartedNs = SystemClock.elapsedRealtimeNanos();
        resetPreviewFrameMetrics();
        resetCaptureFpsMeasurement();
        diagnostics.log("camera segment start: facing=" + facing
                + ", timelineOffsetUs=" + timelineOffsetUs
                + ", textureAvailable=" + previewView.isAvailable());
        previewView.setSurfaceTextureListener(previewListener);
        maybeOpenCamera();
    }

    boolean setCameraFacing(@NonNull RoundVideoSession.CameraFacing facing) {
        requestedFacing = facing;
        Handler handler = cameraHandler;
        if (!active || handler == null) return false;
        handler.post(() -> switchCameraIfNeeded(facing));
        return true;
    }

    float exposureEv() {
        RoundExposure range = exposure;
        return range.supported() ? exposureIndex * range.step() : Float.NaN;
    }

    float setExposureEv(float ev) {
        RoundExposure range = exposure;
        Handler handler = cameraHandler;
        if (!active || stopping || handler == null || !range.supported()) return Float.NaN;
        int next = range.index(ev);
        if (next != exposureIndex) {
            if (useCameraX) {
                if (cameraXBoundGeneration != cameraXGeneration || cameraXSession == null
                        || !cameraXSession.setRecorderExposure(next)) return Float.NaN;
                exposureIndex = next;
            } else {
                exposureIndex = next;
                handler.removeCallbacks(applyExposure);
                handler.post(applyExposure);
            }
        }
        return next * range.step();
    }

    private final Runnable applyExposure = this::applyExposureOnCameraThread;

    private void applyExposureOnCameraThread() {
        if (!active || stopping || switchingCamera || repeatingBuilder == null || captureSession == null) return;
        int requested = exposureIndex;
        try {
            repeatingBuilder.set(CaptureRequest.CONTROL_AE_EXPOSURE_COMPENSATION, requested);
            submitRepeatingRequest();
        } catch (CameraAccessException | IllegalStateException | IllegalArgumentException rejected) {
            // An optional control must never tear down an ongoing recording.
            if (requested == exposureIndex) exposureIndex = 0;
            repeatingBuilder.set(CaptureRequest.CONTROL_AE_EXPOSURE_COMPENSATION, null);
        }
    }

    float getZoomProgress() {
        return zoomProgress;
    }

    /** Both cameras stream at once (the dual PiP can be drawn). */
    boolean isDualActive() {
        return dualActiveMode && !dualDisabled;
    }

    /** The dual PiP's state for the GL processor (any thread: volatile there). */
    void setDualPip(boolean on, float cx, float cy, float radius, float alpha, float swap) {
        final RoundVideoGlProcessor processor = glProcessor;
        if (processor != null) processor.setDualPip(on, cx, cy, radius, alpha, swap);
    }

    boolean isPipCutShown() {
        final RoundVideoGlProcessor processor = glProcessor;
        return processor != null && processor.isPipCutShown();
    }

    void setDualSwapTimeline(float from, float to, long startUptimeMs) {
        final RoundVideoGlProcessor processor = glProcessor;
        if (processor != null) processor.setDualSwapTimeline(from, to, startUptimeMs);
    }

    private RoundVideoDisplayState displayState;
    private RoundVideoDisplayLog displayLog;
    /** Height of the recorded frames (their width is the round's), fixed by the first segment: later ones append to the same track. */
    private volatile int frameHeight;

    /** Where every segment writes how it is shown. Before the first segment. */
    void setDisplay(@NonNull RoundVideoDisplayState state, @NonNull RoundVideoDisplayLog log) {
        displayState = state;
        displayLog = log;
    }

    /**
     * Both cameras at once are known to be out for this session: the device or its encoder cannot,
     * or the attempt failed. Not known before the first segment prepared its cameras.
     */
    boolean isDualRuledOut() {
        final int height = frameHeight;
        return dualDisabled && !dualEndedByZoom || height != 0 && height <= outputSize;
    }

    private static volatile Boolean dualRuledOutByDevice;

    /** Known without opening a camera: the system has no concurrent cameras at all. */
    static boolean isDualRuledOutByDevice(@NonNull Context context) {
        Boolean known = dualRuledOutByDevice;
        if (known != null) return known;
        boolean ruledOut;
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) {
            ruledOut = true;
        } else if (isSamsungExynos()) {
            ruledOut = true;
        } else if (context.getPackageManager().hasSystemFeature(PackageManager.FEATURE_CAMERA_CONCURRENT)) {
            ruledOut = false;
        } else {
            try {
                final CameraManager manager = (CameraManager) context.getSystemService(Context.CAMERA_SERVICE);
                ruledOut = manager.getConcurrentCameraIds().isEmpty();
            } catch (Exception e) {
                return false;
            }
        }
        dualRuledOutByDevice = ruledOut;
        return ruledOut;
    }

    /** The frames have room for both cameras: the encoder took the packed frame. */
    boolean isDualRecordable() {
        return frameHeight > outputSize;
    }

    /** Taller frames on devices that can show both cameras, so both fit in them; the round's square elsewhere. */
    private int chooseFrameHeight(int frameRate) {
        if (dualActiveMode && displayState != null) {
            final int packed = RoundVideoFramePacking.frameHeight(outputSize);
            if (RoundVideoCodecRecorder.supportsSize(outputSize, packed, frameRate)) {
                return packed;
            }
            diagnostics.log("packed frame unsupported by the encoder: " + outputSize + "x" + packed);
        }
        return outputSize;
    }

    void armFlip() {
        final RoundVideoGlProcessor processor = glProcessor;
        if (processor != null) processor.armFlip();
    }

    /** The preview's shape (null: the circle). */
    private volatile float[] shapeRadii;

    private volatile RoundVideoSession.FaceEffect requestedEffect = RoundVideoSession.FaceEffect.NONE;

    void setFaceEffect(RoundVideoSession.FaceEffect effect) {
        requestedEffect = effect;
        RoundVideoGlProcessor processor = glProcessor;
        if (processor != null) processor.faceEffect = effect;
    }

    void setShapeRadii(float[] radii) {
        shapeRadii = radii;
        final RoundVideoGlProcessor processor = glProcessor;
        if (processor != null) processor.setShapeRadii(radii);
    }

    private volatile boolean previewShapeByView;

    void setWindowFrameCost(long costNs) {
        final RoundVideoGlProcessor processor = glProcessor;
        if (processor != null) processor.setWindowFrameCost(costNs);
    }

    boolean isShapeTurning() {
        final RoundVideoGlProcessor processor = glProcessor;
        return processor != null && processor.isShapeTurning();
    }

    void setPreviewShapeByView(boolean byView) {
        previewShapeByView = byView;
        final RoundVideoGlProcessor processor = glProcessor;
        if (processor != null) processor.setPreviewShapeByView(byView);
    }

    boolean setZoom(float progress) {
        zoomProgress = clamp(progress, 0f, 1f);
        Handler handler = cameraHandler;
        if (!active || handler == null) return false;
        return postLatestZoom(handler, applyZoomRunnable);
    }

    // Both callbacks read the latest volatile zoomProgress when they run. Keep
    // their queue position during a burst of input instead of postponing zoom.
    private static boolean postLatestZoom(Handler handler, Runnable request) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            if (handler.hasCallbacks(request)) return true;
        } else {
            handler.removeCallbacks(request);
        }
        return handler.post(request);
    }

    boolean setTorchEnabled(boolean enabled) {
        Handler handler = cameraHandler;
        if (!active || handler == null) return false;
        handler.post(() -> {
            torchEnabled = enabled;
            torchVerificationPending = isTorchAvailable();
            torchVerificationFrames = 0;
            torchVerificationRetries = 0;
            diagnostics.log("torch requested: enabled=" + enabled
                    + ", available=" + isTorchAvailable()
                    + ", cameraId=" + cameraId
                    + ", facing=" + activeFacing);
            if (useCameraX) {
                int generation = cameraXGeneration;
                mainHandler.post(() -> {
                    if (generation == cameraXGeneration && cameraXSession != null) {
                        cameraXSession.setTorchEnabled(enabled);
                    }
                });
            } else {
                applyRepeatingRequest();
            }
        });
        return true;
    }

    /** The torch on the dual-active standby camera (the one drawn large when the dual PiP is swapped). */
    boolean setStandbyTorchEnabled(boolean enabled) {
        Handler handler = cameraHandler;
        if (!active || handler == null) return false;
        handler.post(() -> {
            if (standbyTorchEnabled == enabled) return;
            standbyTorchEnabled = enabled;
            CameraCaptureSession session = warmCaptureSession;
            diagnostics.log("standby torch requested: enabled=" + enabled
                    + ", available=" + isStandbyTorchAvailable()
                    + ", standbyId=" + (warmCameraDevice != null ? warmCameraDevice.getId() : null));
            if (!dualActiveMode || session == null || warmCameraDevice == null || warmCameraSelection == null
                    || secondaryRecordingSurface == null) return;
            try {
                warmRepeatingBuilder = createRepeatingRequestBuilder(
                        warmCameraDevice,
                        secondaryRecordingSurface,
                        warmCameraSelection,
                        false,
                        false
                );
                session.setRepeatingRequest(warmRepeatingBuilder.build(), captureCallback, cameraHandler);
            } catch (CameraAccessException | IllegalArgumentException | IllegalStateException e) {
                diagnostics.log("standby torch request failed: " + e.getMessage());
            }
        });
        return true;
    }

    private boolean isStandbyTorchAvailable() {
        return warmCameraSelection != null
                && warmCameraSelection.facing == RoundVideoSession.CameraFacing.BACK
                && hasFlashUnit(warmCameraSelection.characteristics);
    }

    boolean stopSegment() {
        Handler handler = cameraHandler;
        if (!active || stopping || handler == null) return false;
        stopping = true;
        previewTransformEnabled = false;
        diagnostics.log("camera segment stop requested");
        handler.post(() -> {
            active = false;
            cancelCommonStartWait();
            if (recorder != null) {
                long stopPresentationTimeUs = recorder.requestStop();
                if (glProcessor != null && stopPresentationTimeUs != Long.MAX_VALUE) {
                    glProcessor.stopRecordingAt(stopPresentationTimeUs);
                }
            }
            // the file is finished before the camera devices close (close() blocks for ~0.4 s): sending and the
            // preview don't wait for it
            final ArrayList<CameraDevice> devices = releaseSessionsAndSurfaces();
            if (recorder != null) {
                recorder.stop();
                recorder = null;
            }
            stopping = false;
            callback.onRecordingStopped();
            closeDevices(devices);
        });
        return true;
    }

    void release() {
        released = true;
        active = false;
        previewView.setSurfaceTextureListener(null);
        previewView.removeOnLayoutChangeListener(layoutChangeListener);
        Handler handler = cameraHandler;
        HandlerThread thread = cameraThread;
        cameraHandler = null;
        cameraThread = null;
        if (handler == null || thread == null) return;
        handler.post(() -> {
            cancelCommonStartWait();
            if (recorder != null) {
                long stopPresentationTimeUs = recorder.requestStop();
                if (glProcessor != null && stopPresentationTimeUs != Long.MAX_VALUE) {
                    glProcessor.stopRecordingAt(stopPresentationTimeUs);
                }
            }
            closeDevices(releaseSessionsAndSurfaces());
            if (recorder != null) {
                recorder.stop();
                recorder = null;
            }
            if (unsettledOpenRequests > 0) {
                // A result posted to a quit looper is dropped and its device never closed, so
                // the thread lives until every open request has answered.
                diagnostics.log("release waits for camera open results: pending="
                        + unsettledOpenRequests);
                quitWhenOpensSettle = thread;
            } else {
                thread.quitSafely();
            }
        });
    }

    /**
     * Issues one camera open with its own callback. Only the request still current for its role
     * when the device opens may hand it to the controller; a released, stopped or superseded
     * request closes the device it receives.
     */
    @SuppressLint("MissingPermission")
    private void openCameraTracked(@NonNull String id, boolean warm) throws CameraAccessException {
        OpenRequest request = new OpenRequest(warm ? warmDeviceCallback : deviceCallback, warm);
        if (warm) {
            warmOpenRequest = request;
        } else {
            mainOpenRequest = request;
        }
        try {
            cameraManager.openCamera(id, request, cameraHandler);
        } catch (CameraAccessException | RuntimeException e) {
            request.settle();
            if (warm ? warmOpenRequest == request : mainOpenRequest == request) {
                if (warm) warmOpenRequest = null; else mainOpenRequest = null;
            }
            throw e;
        }
    }

    private final class OpenRequest extends CameraDevice.StateCallback {
        private final CameraDevice.StateCallback delegate;
        private final boolean warm;
        private boolean settled;
        /** The delegate received the opened device and owns it from then on. */
        private boolean adopted;
        /** Any callback reached the delegate, so it also expects the device's onClosed. */
        private boolean delivered;

        OpenRequest(@NonNull CameraDevice.StateCallback delegate, boolean warm) {
            this.delegate = delegate;
            this.warm = warm;
            unsettledOpenRequests++;
        }

        void settle() {
            if (settled) return;
            settled = true;
            unsettledOpenRequests--;
            HandlerThread thread = quitWhenOpensSettle;
            if (unsettledOpenRequests <= 0 && thread != null) {
                quitWhenOpensSettle = null;
                diagnostics.log("camera open results settled after release; quitting thread");
                thread.quitSafely();
            }
        }

        private boolean isCurrent() {
            return !released && (warm ? warmOpenRequest : mainOpenRequest) == this;
        }

        private void detach() {
            if (warm ? warmOpenRequest == this : mainOpenRequest == this) {
                if (warm) warmOpenRequest = null; else mainOpenRequest = null;
            }
        }

        @Override
        public void onOpened(@NonNull CameraDevice device) {
            boolean current = isCurrent();
            detach();
            settle();
            if (!current) {
                diagnostics.log("stale camera open closed: id=" + device.getId()
                        + ", warm=" + warm + ", released=" + released);
                device.close();
                return;
            }
            adopted = true;
            delivered = true;
            ownedDevices.add(device);
            delegate.onOpened(device);
        }

        @Override
        public void onDisconnected(@NonNull CameraDevice device) {
            boolean current = isCurrent();
            settle();
            if (released || !adopted && !current) {
                device.close();
                return;
            }
            detach();
            delivered = true;
            delegate.onDisconnected(device);
        }

        @Override
        public void onError(@NonNull CameraDevice device, int error) {
            boolean current = isCurrent();
            settle();
            if (released || !adopted && !current) {
                diagnostics.log("stale camera error ignored: id=" + device.getId()
                        + ", error=" + cameraErrorName(error) + ", warm=" + warm);
                device.close();
                return;
            }
            detach();
            delivered = true;
            delegate.onError(device, error);
        }

        @Override
        public void onClosed(@NonNull CameraDevice device) {
            // A device that failed before opening is still closed by the delegate and tracked in
            // closingDevices until this callback, so it is forwarded after any delivery.
            if (delivered && !released) delegate.onClosed(device);
        }
    }

    private void ensureThread() {
        if (cameraThread != null) return;
        cameraThread = new HandlerThread(useCameraX ? "RoundVideoCameraX" : "RoundVideoCamera2");
        cameraThread.start();
        cameraHandler = new Handler(cameraThread.getLooper());
    }

    private final Runnable applyZoomRunnable = this::applyZoomRequest;

    /**
     * Some HALs (Oppo) reject or crash on a zoom change while the other camera streams
     * concurrently, so the first zoom ends dual-active and is applied once the standby closed.
     */
    private void applyZoomRequest() {
        if (!active || stopping || switchingCamera) return;
        float targetRatio = minimumZoomRatio + zoomProgress * (maximumZoomRatio - minimumZoomRatio);
        if (useCameraX) {
            CameraXInput input = cameraXActiveInput;
            if (input != null && input.facing() == RoundVideoSession.CameraFacing.BACK) {
                if (Math.abs(targetRatio - 1f) < .001f) {
                    targetRatio = 1f;
                    if (lastRearRatio > 1.001f) {
                        returnedToMainAt = SystemClock.elapsedRealtime();
                        Perf.roundEvent(Perf.RoundEvent.RETURN_TO_1X);
                    }
                } else {
                    returnedToMainAt = 0;
                }
                lastRearRatio = targetRatio;
            }
            if (input != null && !cameraXSeparateUltrawideUnavailable
                    && input.separateUltrawide() < 1f && (input.ultrawideActive() || input.minZoom() >= 0.95f)
                    && input.facing() == RoundVideoSession.CameraFacing.BACK) {
                boolean useUltrawide = input.ultrawideActive() ? targetRatio < 1f : targetRatio < 0.97f;
                if (useUltrawide != input.ultrawideActive()) {
                    cameraXPendingZoomRatio = targetRatio;
                    switchingCamera = notifySwitchCompletion = true;
                    callback.onCameraSwitchStarted(activeFacing);
                    glProcessor.beginCameraSwitch(activeFacing, activeFacing, true);
                    cameraXConfigured = false;
                    openCameraXIfReady();
                    return;
                }
            }
            postLatestZoom(mainHandler, applyCameraXZoom);
            return;
        }
        if (dualActiveMode && Math.abs(targetRatio - 1f) > 0.01f) {
            if (!active || switchingCamera || captureSession == null
                    || !activeDualSessionConfigured) {
                return;
            }
            dualEndedByZoom = true;
            disableDualActive("zoom requested", null, AfterClose.APPLY_REQUEST);
            return;
        }
        applyRepeatingRequest();
    }

    private void applyCameraXZoomOnMainThread() {
        if (cameraXBoundGeneration == cameraXGeneration && cameraXSession != null && active && !stopping) {
            float ratio = minimumZoomRatio + zoomProgress * (maximumZoomRatio - minimumZoomRatio);
            ZoomState state = cameraXSession.getZoomState(activeFacing == RoundVideoSession.CameraFacing.FRONT);
            if (state == null) return;
            if (cameraXSession.isRecorderUltrawideActive()) {
                ratio /= cameraXSession.getRecorderUltrawideRatio(false);
            }
            if (Math.abs(ratio - 1f) < .001f) ratio = 1f;
            cameraXSession.setZoomRatio(Math.max(state.getMinZoomRatio(), Math.min(state.getMaxZoomRatio(), ratio)));
        }
    }

    private final TextureView.SurfaceTextureListener previewListener =
            new TextureView.SurfaceTextureListener() {
                @Override
                public void onSurfaceTextureAvailable(
                        @NonNull SurfaceTexture surfaceTexture,
                        int width,
                        int height
                ) {
                    diagnostics.log("preview surface available: view=" + width + "x" + height);
                    maybeOpenCamera();
                }

                @Override
                public void onSurfaceTextureSizeChanged(
                        @NonNull SurfaceTexture surfaceTexture,
                        int width,
                        int height
                ) {
                    diagnostics.log("preview surface size changed: view=" + width + "x" + height);
                    updatePreviewTransform();
                }

                @Override
                public boolean onSurfaceTextureDestroyed(@NonNull SurfaceTexture surfaceTexture) {
                    diagnostics.log("preview surface destroyed: active=" + active + ", stopping=" + stopping);
                    if (active && !stopping) {
                        reportError(new IllegalStateException("Preview SurfaceTexture was destroyed"));
                    }
                    return true;
                }

                @Override
                public void onSurfaceTextureUpdated(@NonNull SurfaceTexture surfaceTexture) {
                    final RoundVideoGlProcessor processor = glProcessor;
                    if (processor == null) return;
                    long timestampNs = surfaceTexture.getTimestamp();
                    processor.onPreviewShown(timestampNs);
                    if (!livePreviewFrameReported && firstFrameReceived) {
                        livePreviewFrameReported = true;
                        callback.onLivePreviewFirstFrame();
                    }
                    if (!diagnostics.isEnabled()) return;
                    long now = SystemClock.elapsedRealtimeNanos();
                    if (previewFpsStartedNs == 0L) {
                        previewFpsStartedNs = now;
                        diagnostics.log("preview frame delivery started: thread="
                                + Thread.currentThread().getName()
                                + ", view=" + previewView.getWidth() + "x" + previewView.getHeight()
                                + ", buffer=" + glPreviewBufferSize()
                                + ", attached=" + previewView.isAttachedToWindow()
                                + ", shown=" + previewView.isShown()
                                + ", alpha=" + previewView.getAlpha()
                                + ", hardwareAccelerated=" + previewView.isHardwareAccelerated()
                                + ", displayRefreshRate=" + (previewView.getDisplay() == null
                                ? "unknown" : previewView.getDisplay().getRefreshRate()));
                    }
                    if (previewLastCallbackNs != 0L) {
                        recordPreviewInterval(now - previewLastCallbackNs);
                    }
                    previewLastCallbackNs = now;
                    if (timestampNs > previewLastTimestampNs) {
                        if (previewTimestampFirstNs == 0L) previewTimestampFirstNs = timestampNs;
                        previewTimestampLastNs = timestampNs;
                        previewTimestampFrames++;
                    } else if (previewLastTimestampNs != 0L) {
                        previewTimestampNonMonotonic++;
                    }
                    previewLastTimestampNs = timestampNs;
                    previewFrames++;
                    long elapsedNs = now - previewFpsStartedNs;
                    if (elapsedNs >= FRAME_METRICS_PERIOD_NS) {
                        logPreviewFrameMetrics(now, elapsedNs);
                    }
                }
            };

    private void maybeOpenCamera() {
        Handler handler = cameraHandler;
        if (!active || handler == null || !previewView.isAvailable()) return;
        handler.post(this::openCameraIfReady);
    }

    @SuppressLint("MissingPermission")
    private void openCameraIfReady() {
        if (!active || isOpening() || cameraDevice != null) return;
        if (ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA)
                != PackageManager.PERMISSION_GRANTED) {
            reportError(new SecurityException("Camera permission is not granted"));
            return;
        }
        if (ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO)
                != PackageManager.PERMISSION_GRANTED) {
            reportError(new SecurityException("Audio recording permission is not granted"));
            return;
        }
        if (useCameraX) {
            openCameraXIfReady();
            return;
        }
        try {
            switchSelectionStartedNs = SystemClock.elapsedRealtimeNanos();
            selectCameraAndSizes(requestedFacing);
            initializeZoomForSelectedCamera();
            long selectionElapsedMs = elapsedMs(switchSelectionStartedNs);
            if (cameraDevice == null && recorder == null) {
                prepareDualActiveSupport();
            }
            SurfaceTexture previewTexture = previewView.getSurfaceTexture();
            if (previewTexture == null) return;
            configurePreviewBuffer(previewTexture);
            if (previewSurface == null) previewSurface = new Surface(previewTexture);
            if (recorder == null) {
                createRecordingPipelineWithFallback();
            } else if (glProcessor != null) {
                glProcessor.updateInputConfiguration(
                        recordingSize,
                        sourceCropSize,
                        isCameraTimestampRealtime()
                );
                if (!dualActiveMode && activeInputSecondary) {
                    activeInputSecondary = false;
                    glProcessor.setSecondaryInputActive(false);
                }
                recordingSurface = glProcessor.getCameraSurface();
                secondaryRecordingSurface = dualActiveMode
                        ? glProcessor.getSecondaryCameraSurface()
                        : null;
            }
            openStandbyCameraIfNeeded();
            cameraOpenRequestedNs = SystemClock.elapsedRealtimeNanos();
            diagnostics.log("camera open requested: id=" + cameraId
                    + ", recording=" + recordingSize
                    + ", crop=" + sourceCropSize
                    + ", selectionElapsedMs=" + selectionElapsedMs
                    + ", dualActive=" + dualActiveMode);
            openCameraTracked(cameraId, false);
        } catch (Exception e) {
            reportError(e);
        }
    }

    private boolean wantsCameraXUltrawide(RoundVideoSession.CameraFacing facing) {
        if (facing != RoundVideoSession.CameraFacing.BACK || cameraXSeparateUltrawideUnavailable) return false;
        if (Float.isFinite(cameraXPendingZoomRatio)) return cameraXPendingZoomRatio < 1f;
        if (zoomFacing == facing && maximumZoomRatio > minimumZoomRatio) {
            // Continuing the same camera: the previous segment may have kept a
            // manual zoom, or reset it to the user's default while paused.
            return minimumZoomRatio + zoomProgress * (maximumZoomRatio - minimumZoomRatio) < 0.999f;
        }
        return ChatsConfig.startWithWideAngleCamera.Bool();
    }

    private void openCameraXIfReady() {
        SurfaceTexture previewTexture = previewView.getSurfaceTexture();
        Handler handler = cameraHandler;
        if (previewTexture == null || handler == null || cameraXOpening || cameraXConfigured || stopping) return;
        final int generation = ++cameraXGeneration;
        final RoundVideoSession.CameraFacing facing = requestedFacing;
        final boolean prefer60 = encoderFrameRate == 60
                || (encoderFrameRate == 0 && requestedFrameRate == RoundVideoSession.FrameRate.FPS_60);
        final boolean useUltrawide = wantsCameraXUltrawide(facing);
        cameraXUseSeparateUltrawide = useUltrawide;
        // CameraX falls back to one camera if the pair cannot sustain the requested range.
        final boolean warmSwitch = !useUltrawide && recorder == null && CameraXSession.isRoundDualAvailable(context);
        cameraXOpening = true;
        cameraXActiveInput = cameraXStandbyInput = null;
        if (cameraXPendingStandby != null) {
            cameraXPendingStandby.willNotProvideSurface();
            cameraXPendingStandby = null;
        }
        configurePreviewBuffer(previewTexture);
        if (previewSurface == null) previewSurface = new Surface(previewTexture);
        handler.removeCallbacks(cameraXStartTimeout);
        handler.postDelayed(cameraXStartTimeout, CAMERA_X_START_TIMEOUT_MS);
        mainHandler.post(() -> {
            if (generation != cameraXGeneration || !active || stopping) return;
            closeCameraXOnMainThread();
            CameraXSession session = new CameraXSession(new CameraXSession.CameraLifecycle(),
                    request -> onCameraXSurfaceRequested(generation, facing,
                            cameraXSession != null && cameraXSession.isDualMode()
                                    ? RoundVideoSession.CameraFacing.FRONT : facing, request));
            if (warmSwitch) {
                session.setSecondSurfaceProvider(request -> onCameraXSurfaceRequested(generation, facing,
                        RoundVideoSession.CameraFacing.BACK, request));
            }
            cameraXSession = session;
            cameraXBoundGeneration = generation;
            session.configureForRecorder(prefer60, useUltrawide, outputSize, error -> postToCameraThread(() -> {
                if (generation == cameraXGeneration && active && !stopping) onCameraXError(error);
            }));
            session.initCamera(context, facing == RoundVideoSession.CameraFacing.FRONT, warmSwitch, null);
        });
    }

    private boolean canRetryMainLens(long now) {
        return !retriedMainLens && returnedToMainAt > 0 && now - returnedToMainAt <= 1000
                && active && !stopping && !switchingCamera && cameraXConfigured && !cameraXOpening
                && activeFacing == RoundVideoSession.CameraFacing.BACK && requestedFacing == activeFacing
                && recorder != null && recorder.isStarted() && glProcessor != null && !glProcessor.isDualPipActive();
    }

    private boolean lostOnlyStandby(Exception error) {
        if (!(error instanceof CameraXSession.CameraStateFailure failure)
                || cameraXStandbyInput == null || cameraXActiveInput == null
                || cameraXStandbyInput.facing() == activeFacing || requestedFacing != activeFacing
                || switchingCamera || !cameraXConfigured || cameraXOpening
                || recorder == null || !recorder.isStarted() || glProcessor == null || glProcessor.isDualPipActive()) {
            return false;
        }
        return failure.facing == (cameraXStandbyInput.facing() == RoundVideoSession.CameraFacing.FRONT
                ? androidx.camera.core.CameraSelector.LENS_FACING_FRONT : androidx.camera.core.CameraSelector.LENS_FACING_BACK);
    }

    private void onCameraXError(Exception error) {
        if (lostOnlyStandby(error)) {
            // Never warm-switch to a dead input. Some devices close both streams together.
            cameraXStandbyInput = null;
            Perf.roundEvent(Perf.RoundEvent.STANDBY_LOSS);
            int generation = cameraXGeneration;
            Handler handler = cameraHandler;
            if (handler != null && handler.postDelayed(() -> {
                if (generation == cameraXGeneration && active && !stopping && !switchingCamera
                        && glProcessor != null && SystemClock.elapsedRealtimeNanos() - glProcessor.lastFrameTimeNs() > 600_000_000L) {
                    handleActiveCameraXError(error);
                }
            }, 750)) return;
        }
        handleActiveCameraXError(error);
    }

    private void handleActiveCameraXError(Exception error) {
        // A logical lens handoff can lose the concurrent CameraX session.
        // Rebind once without standby and retain the encoder and audio timeline.
        if (canRetryMainLens(SystemClock.elapsedRealtime())) {
            retriedMainLens = true;
            Perf.roundEvent(Perf.RoundEvent.RETRY_CAMERA);
            diagnostics.error("retrying main camera after zoom", error);
            cameraXPendingZoomRatio = 1f;
            switchingCamera = notifySwitchCompletion = true;
            callback.onCameraSwitchStarted(activeFacing);
            glProcessor.beginCameraSwitch(activeFacing, activeFacing, true);
            cameraXConfigured = false;
            openCameraXIfReady();
            return;
        }
        if (!cameraXUseSeparateUltrawide || cameraXActiveInput != null && !cameraXActiveInput.ultrawideActive()) {
            reportCameraLoss(error);
            return;
        }
        diagnostics.log("Separate ultrawide unavailable: " + error);
        cameraXUseSeparateUltrawide = false;
        cameraXSeparateUltrawideUnavailable = true;
        cameraXOpening = cameraXConfigured = false;
        openCameraXIfReady();
    }

    private void onCameraXSurfaceRequested(int generation, RoundVideoSession.CameraFacing initialFacing,
                                           RoundVideoSession.CameraFacing facing,
                                           @NonNull SurfaceRequest request) {
        CameraXSession session = cameraXSession;
        Handler handler = cameraHandler;
        if (generation != cameraXGeneration || session == null || handler == null || !active || stopping) {
            request.willNotProvideSurface();
            return;
        }
        boolean front = facing == RoundVideoSession.CameraFacing.FRONT;
        ZoomState zoom = session.getZoomState(front);
        CameraXInput input = new CameraXInput(facing, session.getCameraId(front), request.getResolution(),
                zoom == null ? 1f : zoom.getMinZoomRatio(), zoom == null ? 1f : zoom.getMaxZoomRatio(),
                session.getRecordingFrameRate(), session.getRecorderUltrawideRatio(front),
                !front && session.isRecorderUltrawideActive(), session.getRecorderMainMaxZoom());
        if (!handler.post(() -> {
            if (facing == initialFacing) {
                configureCameraXSurface(generation, input, request);
            } else {
                configureCameraXStandby(generation, input, request);
            }
        })) {
            request.willNotProvideSurface();
        }
    }

    private void configureCameraXSurface(int generation, CameraXInput input, @NonNull SurfaceRequest request) {
        if (generation != cameraXGeneration || !active || stopping) {
            request.willNotProvideSurface();
            return;
        }
        try {
            CameraInfo info = applyCameraXInput(input);
            boolean wasSwitch = notifySwitchCompletion;
            if (recorder == null) {
                createRecordingPipeline();
            } else {
                // A different input surface keeps queued frames from the closing camera
                // out of the transition to the newly configured camera.
                if (wasSwitch) activeInputSecondary = !activeInputSecondary;
                if (activeInputSecondary) {
                    glProcessor.configureSecondaryInput(recordingSize, sourceCropSize, isCameraTimestampRealtime());
                } else {
                    glProcessor.updateInputConfiguration(recordingSize, sourceCropSize, isCameraTimestampRealtime());
                }
                if (wasSwitch) {
                    glProcessor.setSecondaryInputActive(activeInputSecondary, () -> postToCameraThread(() -> {
                        if (generation == cameraXGeneration && active && !stopping) {
                            switchingCamera = false;
                            Handler handler = cameraHandler;
                            if (handler != null) handler.removeCallbacks(cameraXStartTimeout);
                            callback.onCameraSwitchFirstFrame();
                            notifyConfigured(info, true);
                        }
                    }));
                }
            }
            cameraXOpening = false;
            cameraXConfigured = true;
            notifySwitchCompletion = false;
            glProcessor.onCameraSessionConfigured();
            Surface surface = activeInputSecondary ? secondaryRecordingSurface : recordingSurface;
            mainHandler.post(() -> {
                if (generation == cameraXGeneration && active && !stopping) {
                    applyCameraXZoomOnMainThread();
                    request.provideSurface(surface, ContextCompat.getMainExecutor(context), result -> {});
                } else {
                    request.willNotProvideSurface();
                }
            });
            if (!wasSwitch) notifyConfigured(info, false);
            if (cameraXPendingStandby != null) {
                SurfaceRequest standby = cameraXPendingStandby;
                cameraXPendingStandby = null;
                configureCameraXStandby(generation, cameraXStandbyInput, standby);
            }
        } catch (Exception e) {
            request.willNotProvideSurface();
            reportCameraLoss(e);
        }
    }

    private CameraInfo applyCameraXInput(CameraXInput input) throws CameraAccessException {
        // A rebind may change the zoom range. Keep the ratio, not the slider fraction.
        float targetRatio = cameraXPendingZoomRatio;
        if (!Float.isFinite(targetRatio) && input.facing() == zoomFacing) {
            targetRatio = minimumZoomRatio + zoomProgress * (maximumZoomRatio - minimumZoomRatio);
        }
        cameraXActiveInput = input;
        returnedToMainAt = 0;
        lastRearRatio = 1f;
        cameraId = input.id();
        characteristics = cameraId == null ? null : cameraManager.getCameraCharacteristics(cameraId);
        selectedFacing = activeFacing = input.facing();
        activeCameraResolution = requestedCameraResolution;
        activeFrameRate = input.fps() >= 60 ? RoundVideoSession.FrameRate.FPS_60 : RoundVideoSession.FrameRate.FPS_30;
        recordingSize = input.size();
        sourceCropSize = Math.min(shortSide(recordingSize), getSourceCropSize(outputResolution, activeCameraResolution));
        boolean separateUltrawide = !cameraXSeparateUltrawideUnavailable && input.separateUltrawide() < 1f
                && (input.ultrawideActive() || input.minZoom() >= 0.95f);
        minimumZoomRatio = separateUltrawide ? input.separateUltrawide() : input.minZoom();
        maximumZoomRatio = Math.min(input.ultrawideActive() ? input.mainMaxZoom() : input.maxZoom(), MAXIMUM_UI_ZOOM_RATIO);
        initializeZoomForSelectedCamera();
        if (Float.isFinite(targetRatio)) {
            float ratio = Math.max(minimumZoomRatio, Math.min(maximumZoomRatio, targetRatio));
            float range = maximumZoomRatio - minimumZoomRatio;
            zoomProgress = range > 0f ? (ratio - minimumZoomRatio) / range : 0f;
            cameraXPendingZoomRatio = Float.NaN;
        }
        diagnostics.log("CameraX zoom range: id=" + cameraId + ", min=" + minimumZoomRatio + ", max=" + maximumZoomRatio);
        return new CameraInfo(cameraId, activeFacing, activeCameraResolution, activeFrameRate,
                recordingSize, minimumZoomRatio, maximumZoomRatio, isTorchAvailable());
    }

    private void configureCameraXStandby(int generation, CameraXInput input, SurfaceRequest request) {
        if (generation != cameraXGeneration || !active || stopping) {
            request.willNotProvideSurface();
            return;
        }
        cameraXStandbyInput = input;
        if (glProcessor == null) {
            if (cameraXPendingStandby != null) cameraXPendingStandby.willNotProvideSurface();
            cameraXPendingStandby = request;
            return;
        }
        try {
            CameraCharacteristics standbyCharacteristics = input.id() == null
                    ? null : cameraManager.getCameraCharacteristics(input.id());
            glProcessor.configureSecondaryInput(input.size(),
                    Math.min(shortSide(input.size()), getSourceCropSize(outputResolution, requestedCameraResolution)),
                    isCameraTimestampRealtime(standbyCharacteristics));
            Surface surface = secondaryRecordingSurface;
            mainHandler.post(() -> {
                if (generation == cameraXGeneration && active && !stopping) {
                    request.provideSurface(surface, ContextCompat.getMainExecutor(context), result -> {});
                } else {
                    request.willNotProvideSurface();
                }
            });
        } catch (CameraAccessException | IllegalArgumentException e) {
            cameraXStandbyInput = null;
            request.willNotProvideSurface();
            diagnostics.log("CameraX concurrent standby unavailable: " + e);
        }
    }

    private boolean switchWarmCameraX(RoundVideoSession.CameraFacing facing) {
        CameraXInput standby = cameraXStandbyInput;
        if (standby == null || standby.facing() != facing
                || !glProcessor.hasReceivedInputFrame(!activeInputSecondary)) return false;
        if (standby.minZoom() >= 0.95f && standby.separateUltrawide() < 1f && wantsCameraXUltrawide(facing)) {
            return false; // the standby camera cannot reach the requested lens
        }
        CameraXInput previous = cameraXActiveInput;
        try {
            CameraInfo info = applyCameraXInput(standby);
            cameraXStandbyInput = previous;
            activeInputSecondary = !activeInputSecondary;
            int generation = cameraXGeneration;
            glProcessor.setSecondaryInputActive(activeInputSecondary, () -> postToCameraThread(() -> {
                if (generation != cameraXGeneration || !active || stopping) return;
                switchingCamera = notifySwitchCompletion = false;
                callback.onCameraSwitchFirstFrame();
                notifyConfigured(info, true);
                diagnostics.log("camera switch path: CAMERAX_CONCURRENT, elapsedMs=" + elapsedMs(cameraSwitchStartedNs));
            }));
            mainHandler.post(() -> {
                if (generation != cameraXGeneration || cameraXSession == null || !active || stopping) return;
                cameraXSession.setTorchEnabled(false);
                cameraXSession.switchCamera();
                cameraXSession.setRecorderExposure(0);
                applyCameraXZoomOnMainThread();
            });
            return true;
        } catch (CameraAccessException | IllegalArgumentException e) {
            diagnostics.log("CameraX concurrent switch unavailable: " + e);
            return false;
        }
    }

    private void closeCameraXOnMainThread() {
        mainHandler.removeCallbacks(applyCameraXZoom);
        if (cameraXSession != null) {
            cameraXSession.closeCamera();
            cameraXSession = null;
        }
    }

    private boolean isOpening() {
        return mainOpenRequest != null;
    }

    private boolean isStandbyOpening() {
        return warmOpenRequest != null;
    }

    /**
     * The preview is always rendered by the GL processor from the single camera stream, so the
     * camera has one output in every mode and the preview shows exactly the recorded crop.
     */
    private void configurePreviewBuffer(@NonNull SurfaceTexture previewTexture) {
        int glPreviewSize = glPreviewBufferSize();
        previewTexture.setDefaultBufferSize(glPreviewSize, glPreviewSize);
    }

    /** Side of the square buffer the GL processor renders the preview into. */
    private int glPreviewBufferSize() {
        return previewSide(previewView.getWidth(), previewView.getHeight(),
                requestedFrameRate == RoundVideoSession.FrameRate.FPS_60);
    }

    static int previewSide(int width, int height, boolean extended) {
        // The GL pass samples the camera directly. Keep the 60 Hz preview within
        // a 720-square fill budget, independently of the 360/480/576 file preset.
        return Math.max(1, Math.min(extended ? 720 : PREVIEW_SHORT_SIDE, Math.min(width, height)));
    }

    private void createRecordingPipeline() throws IOException {
        // Later segments keep the first segment's encoder configuration: a different frame rate
        // can change the SPS, which cannot be appended to the same MP4 track.
        final int frameRate = encoderFrameRate > 0 ? encoderFrameRate : activeFrameRate.getValue();
        if (frameHeight == 0) {
            frameHeight = chooseFrameHeight(frameRate);
        }
        recorder = new RoundVideoCodecRecorder(
                writer,
                timelineOffsetUs,
                outputSize,
                frameHeight,
                videoBitrate,
                frameRate,
                diagnostics,
                callback::onError,
                callback::onSegmentInterrupted,
                callback::onAudioAmplitude
        );
        Surface encoderSurface = recorder.prepare();
        glProcessor = new RoundVideoGlProcessor(
                recordingSize,
                encoderSurface,
                previewSurface,
                dualActiveMode || useCameraX,
                outputSize,
                sourceCropSize,
                isCameraTimestampRealtime(),
                compositionEnabled,
                diagnostics,
                0,
                recorder,
                callback::onError
        );
        glProcessor.faceEffect = requestedEffect;
        glProcessor.setFirstFrameListener(() -> {
            firstFrameReceived = true;
            Handler handler = cameraHandler;
            if (handler != null) handler.post(this::startRecordingAfterFirstFrame);
        });
        appliedDisplayRotation = displayRotationDegrees();
        glProcessor.setDisplayRotation(appliedDisplayRotation);
        if (displayState != null && displayLog != null) {
            final RoundVideoCodecRecorder segmentRecorder = recorder;
            displayLog.startSegment();
            glProcessor.setDisplay(frameHeight, displayState, displayLog, segmentRecorder::requestSyncFrame);
        }
        glProcessor.setShapeRadii(shapeRadii);
        glProcessor.setPreviewShapeByView(previewShapeByView);
        final long keyframeOffsetUs = timelineOffsetUs;
        glProcessor.setKeyframeListener(AndroidUtilities.dp(56),
                (presentationTimeUs, bitmap) -> callback.onKeyframe(keyframeOffsetUs + presentationTimeUs, bitmap));
        glProcessor.setPreviewReveal(timelineOffsetUs == 0);
        recordingSurface = glProcessor.start();
        if (dualActiveMode) {
            CameraSelection secondarySelection = selectionForFacing(
                    selectedFacing == RoundVideoSession.CameraFacing.FRONT
                            ? RoundVideoSession.CameraFacing.BACK
                            : RoundVideoSession.CameraFacing.FRONT
            );
            if (secondarySelection == null) {
                throw new IllegalStateException("Secondary camera selection is unavailable");
            }
            glProcessor.configureSecondaryInput(
                    secondarySelection.recordingSize,
                    secondarySelection.sourceCropSize,
                    isCameraTimestampRealtime(secondarySelection.characteristics)
            );
        }
        secondaryRecordingSurface = dualActiveMode || useCameraX ? glProcessor.getSecondaryCameraSurface() : null;
    }

    private void createRecordingPipelineWithFallback() throws IOException {
        try {
            createRecordingPipeline();
        } catch (IOException | RuntimeException e) {
            if (!dualActiveMode) throw e;
            diagnostics.log("camera dual-active fallback: reason=GL pipeline initialization failed"
                    + ", error=" + e);
            if (glProcessor != null) {
                glProcessor.stop();
                glProcessor = null;
            }
            if (recorder != null) {
                recorder.stop();
                recorder = null;
            }
            recordingSurface = null;
            secondaryRecordingSurface = null;
            dualActiveMode = false;
            dualPairSupported = false;
            dualDisabled = true;
            if (timelineOffsetUs == 0) {
                frameHeight = 0;
            }
            createRecordingPipeline();
        }
    }

    private void notifyConfigured(CameraInfo info, boolean switching) {
        Perf.roundStart(info.facing == RoundVideoSession.CameraFacing.FRONT, useCameraX,
                info.recordingSize.getWidth(), info.recordingSize.getHeight(), sourceCropSize,
                outputSize, info.frameRate.getValue());
        callback.onConfigured(info, switching);
    }

    private void switchCameraIfNeeded(@NonNull RoundVideoSession.CameraFacing facing) {
        if (!active || switchingCamera || facing == activeFacing || (useCameraX && !cameraXConfigured)) return;
        switchingCamera = true;
        notifySwitchCompletion = true;
        torchEnabled = false;
        standbyTorchEnabled = false;
        torchVerificationPending = false;
        Perf.roundEnd();
        if (facing == RoundVideoSession.CameraFacing.FRONT && app.exteraless.chats.ChatsConfig.frontMosaic.Bool()) {
            setFaceEffect(RoundVideoSession.FaceEffect.MOSAIC);
        }
        callback.onCameraSwitchStarted(facing);
        cameraSwitchStartedNs = SystemClock.elapsedRealtimeNanos();
        diagnostics.log("camera device switch started: from=" + activeFacing + ", to=" + facing);
        if (useCameraX) {
            if (switchWarmCameraX(facing)) return;
            glProcessor.beginCameraSwitch(activeFacing, facing, true);
            cameraXConfigured = false;
            openCameraXIfReady();
            return;
        }
        if (switchDualActiveCamera(facing)) {
            return;
        }
        if (dualActiveMode) {
            pendingWarmSwitchFacing = facing;
            diagnostics.log("camera switch path: waiting for DUAL_ACTIVE standby session");
            return;
        }
        if (glProcessor != null) glProcessor.beginCameraSwitch(activeFacing, facing);
        continueSequentialSwitch();
    }

    private boolean switchDualActiveCamera(
            @NonNull RoundVideoSession.CameraFacing facing
    ) {
        if (!dualActiveMode
                || !activeDualSessionConfigured
                || !warmDualSessionConfigured
                || cameraDevice == null
                || warmCameraDevice == null
                || captureSession == null
                || warmCaptureSession == null
                || warmCameraSelection == null
                || warmCameraSelection.facing != facing
                || glProcessor == null) {
            return false;
        }

        CameraDevice previousDevice = cameraDevice;
        cameraDevice = warmCameraDevice;
        warmCameraDevice = previousDevice;

        CameraCaptureSession previousSession = captureSession;
        captureSession = warmCaptureSession;
        warmCaptureSession = previousSession;

        CaptureRequest.Builder previousBuilder = repeatingBuilder;
        repeatingBuilder = warmRepeatingBuilder;
        warmRepeatingBuilder = previousBuilder;

        Surface previousSurface = recordingSurface;
        recordingSurface = secondaryRecordingSurface;
        secondaryRecordingSurface = previousSurface;

        CameraSelection previousSelection = selectionForFacing(activeFacing);
        CameraSelection targetSelection = warmCameraSelection;
        warmCameraSelection = previousSelection;
        applySelection(targetSelection);
        initializeZoomForSelectedCamera();
        activeFacing = facing;
        try {
            repeatingBuilder = createRepeatingRequestBuilder(
                    cameraDevice,
                    recordingSurface,
                    targetSelection,
                    true,
                    false
            );
            captureSession.setRepeatingRequest(
                    repeatingBuilder.build(),
                    captureCallback,
                    cameraHandler
            );
            if (warmCameraSelection != null) {
                warmRepeatingBuilder = createRepeatingRequestBuilder(
                        warmCameraDevice,
                        secondaryRecordingSurface,
                        warmCameraSelection,
                        false,
                        false
                );
                warmCaptureSession.setRepeatingRequest(
                        warmRepeatingBuilder.build(),
                        captureCallback,
                        cameraHandler
                );
            }
        } catch (CameraAccessException | IllegalArgumentException | IllegalStateException e) {
            fallbackFromDualMode("role switch request failed", e, false);
            return true;
        }
        activeInputSecondary = !activeInputSecondary;
        long switchStartedNs = cameraSwitchStartedNs;
        RoundVideoSession.CameraFacing switchedFacing = facing;
        glProcessor.setSecondaryInputActive(activeInputSecondary, () -> previewView.post(() -> {
            if (!active || activeFacing != switchedFacing) return;
            diagnostics.log("camera switch first preview frame: path=DUAL_ACTIVE"
                    + ", totalElapsedMs=" + elapsedMs(switchStartedNs));
            callback.onCameraSwitchFirstFrame();
        }));

        activeDualSessionConfigured = true;
        warmDualSessionConfigured = true;
        notifySwitchCompletion = false;
        switchingCamera = false;
        resetCaptureFpsMeasurement();

        diagnostics.log("camera switch path: DUAL_ACTIVE, activeId=" + cameraDevice.getId()
                + ", standbyId=" + warmCameraDevice.getId()
                + ", input=" + (activeInputSecondary ? 1 : 0)
                + ", elapsedMs=" + elapsedMs(cameraSwitchStartedNs));
        previewView.post(RoundVideoCameraController.this::updatePreviewTransform);
        notifyConfigured(
                new CameraInfo(
                        cameraId,
                        activeFacing,
                        activeCameraResolution,
                        activeFrameRate,
                        recordingSize,
                        minimumZoomRatio,
                        maximumZoomRatio,
                        isTorchAvailable()
                ),
                true
        );
        return true;
    }

    private void completePendingDualSwitchIfReady() {
        RoundVideoSession.CameraFacing pending = pendingWarmSwitchFacing;
        if (pending == null
                || !dualActiveMode
                || !activeDualSessionConfigured
                || !warmDualSessionConfigured) {
            return;
        }
        pendingWarmSwitchFacing = null;
        if (!switchDualActiveCamera(pending)) {
            switchingCamera = false;
            switchCameraIfNeeded(pending);
        }
    }

    private void continueSequentialSwitch() {
        pendingWarmSwitchFacing = null;
        diagnostics.log("camera switch path: sequential"
                + (dualPairSupported
                ? ", reason=standby session not ready"
                : ", reason=concurrent pair unavailable"));
        closeCaptureSession();
        if (cameraDevice != null) {
            CameraDevice device = cameraDevice;
            cameraDevice = null;
            cameraCloseRequestedNs = SystemClock.elapsedRealtimeNanos();
            closeDevice(device, AfterClose.REOPEN);
        } else if (!isOpening()) {
            switchingCamera = false;
            openCameraIfReady();
        }
        // Otherwise an open for the previous facing is in flight: its result arrives while
        // switchingCamera is set, is closed, and the target is opened after that.
    }

    /**
     * Issues the only close() the controller ever calls on a device it owns. The device stays
     * in {@link #closingDevices} until onClosed, so its late callbacks are ignored, and the
     * continuation runs once nothing is closing any more.
     */
    private void closeDevice(@NonNull CameraDevice device, @NonNull AfterClose action) {
        if (!closingDevices.contains(device)) closingDevices.add(device);
        if (action != AfterClose.NONE) afterClose = action;
        device.close();
    }

    private boolean isClosing(@NonNull CameraDevice device) {
        return closingDevices.contains(device);
    }

    private void onOwnedDeviceClosed(@NonNull CameraDevice device) {
        ownedDevices.remove(device);
        closingDevices.remove(device);
        if (device == cameraDevice) cameraDevice = null;
        if (device == warmCameraDevice) warmCameraDevice = null;
        diagnostics.log("camera device closed: id=" + device.getId()
                + ", owned=" + ownedDevices.size()
                + ", closing=" + closingDevices.size()
                + ", afterClose=" + afterClose
                + ", closeElapsedMs=" + elapsedMs(cameraCloseRequestedNs));
        if (!closingDevices.isEmpty()) return;
        AfterClose action = afterClose;
        afterClose = AfterClose.NONE;
        if (!active || stopping || action == AfterClose.NONE) return;
        switch (action) {
            case REOPEN:
                switchingCamera = false;
                openCameraIfReady();
                break;
            case RETRY_SESSION:
                if (cameraDevice != null && captureSession == null) {
                    diagnostics.log("retrying capture session after standby camera closed");
                    createCaptureSession();
                }
                break;
            case CONTINUE_SWITCH:
                diagnostics.log("continuing pending switch after DUAL_ACTIVE fallback");
                continueSequentialSwitch();
                break;
            case APPLY_REQUEST:
                applyRepeatingRequest();
                break;
            default:
                break;
        }
    }

    /** Closes every owned device and opens the requested camera again once all are gone. */
    private void closeAllAndReopen(@NonNull String reason, @Nullable Exception error) {
        dualDisabled = true;
        dualPairSupported = false;
        dualActiveMode = false;
        pendingWarmSwitchFacing = null;
        closeCaptureSession();
        closeWarmCaptureSession();
        cameraDevice = null;
        warmCameraDevice = null;
        warmCameraSelection = null;
        // Opens still in flight are superseded: their devices are closed when they arrive.
        mainOpenRequest = null;
        warmOpenRequest = null;
        diagnostics.log("camera recovery: reason=" + reason
                + ", target=" + requestedFacing
                + ", devices=" + ownedDevices.size()
                + ", switchElapsedMs=" + elapsedMs(cameraSwitchStartedNs)
                + (error == null ? "" : ", error=" + error));
        if (ownedDevices.isEmpty()) {
            switchingCamera = false;
            if (active && !stopping) openCameraIfReady();
            return;
        }
        cameraCloseRequestedNs = SystemClock.elapsedRealtimeNanos();
        for (CameraDevice device : new ArrayList<>(ownedDevices)) {
            closeDevice(device, AfterClose.REOPEN);
        }
    }

    private final CameraDevice.StateCallback deviceCallback = new CameraDevice.StateCallback() {
        @Override
        public void onOpened(@NonNull CameraDevice device) {
            diagnostics.log("camera opened: id=" + device.getId()
                    + ", elapsedMs=" + elapsedMs(cameraOpenRequestedNs)
                    + (notifySwitchCompletion ? ", switchElapsedMs="
                    + elapsedMs(cameraSwitchStartedNs) : ""));
            if (!active || switchingCamera) {
                closeDevice(device, switchingCamera ? AfterClose.REOPEN : AfterClose.NONE);
                return;
            }
            cameraDevice = device;
            if (dualActiveMode) {
                if (isStandbyOpening() || warmCameraDevice == null) {
                    diagnostics.log("active camera opened; waiting for dual peer before sessions");
                } else {
                    createDualCaptureSessions();
                }
            } else {
                createCaptureSession();
            }
        }

        @Override
        public void onDisconnected(@NonNull CameraDevice device) {
            diagnostics.log("camera disconnected: id=" + device.getId()
                    + ", closing=" + isClosing(device));
            if (isClosing(device)) {
                device.close();
                return;
            }
            if (device == warmCameraDevice) {
                handleStandbyDeviceFailure(device, "disconnected", null);
                return;
            }
            boolean unexpected = active && !stopping && !switchingCamera;
            if (cameraDevice == device) {
                closeCaptureSession();
                cameraDevice = null;
            }
            closeDevice(device, AfterClose.NONE);
            if (unexpected) {
                reportCameraLoss(new IllegalStateException("Camera device disconnected"));
            }
        }

        @Override
        public void onError(@NonNull CameraDevice device, int error) {
            diagnostics.log("camera error: id=" + device.getId()
                    + ", error=" + cameraErrorName(error) + " (" + error + ")"
                    + ", closing=" + isClosing(device));
            if (isClosing(device)) {
                device.close();
                return;
            }
            if (device == warmCameraDevice) {
                handleStandbyDeviceFailure(
                        device,
                        "error=" + cameraErrorName(error) + " (" + error + ")",
                        null
                );
                return;
            }
            if (cameraDevice == device) {
                closeCaptureSession();
                cameraDevice = null;
            }
            closeDevice(device, AfterClose.NONE);
            reportCameraLoss(new IllegalStateException("Camera device error: "
                    + cameraErrorName(error) + " (" + error + ")"));
        }

        @Override
        public void onClosed(@NonNull CameraDevice device) {
            onOwnedDeviceClosed(device);
        }
    };

    /** Callback of the standby camera opened for dual-active; roles may swap after a switch. */
    private final CameraDevice.StateCallback warmDeviceCallback =
            new CameraDevice.StateCallback() {
                @Override
                public void onOpened(@NonNull CameraDevice device) {
                    if (!active || stopping || !dualActiveMode
                            || warmCameraSelection == null
                            || !device.getId().equals(warmCameraSelection.id)) {
                        diagnostics.log("stale warm camera open ignored: id=" + device.getId());
                        closeDevice(device, AfterClose.NONE);
                        return;
                    }
                    warmCameraDevice = device;
                    diagnostics.log("warm camera opened: id=" + device.getId()
                            + ", facing=" + warmCameraSelection.facing
                            + ", elapsedMs=" + elapsedMs(warmCameraOpenRequestedNs));
                    if (cameraDevice != null && captureSession == null && !switchingCamera) {
                        diagnostics.log("both camera devices opened; configuring dual sessions");
                        createDualCaptureSessions();
                    }
                }

                @Override
                public void onDisconnected(@NonNull CameraDevice device) {
                    diagnostics.log("warm camera disconnected: id=" + device.getId()
                            + ", closing=" + isClosing(device));
                    if (isClosing(device)) {
                        device.close();
                        return;
                    }
                    handleStandbyDeviceFailure(device, "disconnected", null);
                }

                @Override
                public void onError(@NonNull CameraDevice device, int error) {
                    diagnostics.log("warm camera error: id=" + device.getId()
                            + ", error=" + cameraErrorName(error) + " (" + error + ")"
                            + ", closing=" + isClosing(device));
                    if (isClosing(device)) {
                        device.close();
                        return;
                    }
                    handleStandbyDeviceFailure(
                            device,
                            "error=" + cameraErrorName(error) + " (" + error + ")",
                            new IllegalStateException("Warm camera device error: "
                                    + cameraErrorName(error) + " (" + error + ")")
                    );
                }

                @Override
                public void onClosed(@NonNull CameraDevice device) {
                    onOwnedDeviceClosed(device);
                }
            };

    private void openStandbyCameraIfNeeded() {
        if (!dualActiveMode || dualDisabled
                || isStandbyOpening() || warmCameraDevice != null) {
            return;
        }
        CameraSelection selection = selectionForFacing(
                selectedFacing == RoundVideoSession.CameraFacing.FRONT
                        ? RoundVideoSession.CameraFacing.BACK
                        : RoundVideoSession.CameraFacing.FRONT
        );
        if (selection == null) return;
        try {
            warmCameraSelection = selection;
            warmCameraOpenRequestedNs = SystemClock.elapsedRealtimeNanos();
            diagnostics.log("warm camera open requested: id=" + selection.id
                    + ", facing=" + selection.facing);
            openCameraTracked(selection.id, true);
        } catch (Exception e) {
            disableDualActive("standby open request failed", e);
        }
    }

    /**
     * A device opened as the standby failed. If it has become the active device through a
     * dual role switch the active segment is lost; otherwise dual-active ends and the session
     * continues on the active device alone.
     */
    private void handleStandbyDeviceFailure(
            @NonNull CameraDevice device,
            @NonNull String reason,
            @Nullable Exception error
    ) {
        if (device == cameraDevice) {
            closeCaptureSession();
            cameraDevice = null;
            closeDevice(device, AfterClose.NONE);
            reportCameraLoss(error != null
                    ? error
                    : new IllegalStateException("Active camera " + reason));
            return;
        }
        if (device == warmCameraDevice) warmCameraDevice = null;
        if (!dualActiveMode) {
            closeDevice(device, AfterClose.NONE);
            return;
        }
        diagnostics.log("camera dual-active fallback: reason=standby device " + reason
                + (error == null ? "" : ", error=" + error));
        dualActiveMode = false;
        dualPairSupported = false;
        dualDisabled = true;
        warmCameraSelection = null;
        closeWarmCaptureSession();
        boolean retrySession = active
                && cameraDevice != null
                && captureSession == null
                && !switchingCamera;
        boolean continueSwitch = switchingCamera && pendingWarmSwitchFacing != null;
        closeDevice(
                device,
                retrySession
                        ? AfterClose.RETRY_SESSION
                        : continueSwitch ? AfterClose.CONTINUE_SWITCH : AfterClose.NONE
        );
    }

    private void disableDualActive(@NonNull String reason, @Nullable Exception error) {
        disableDualActive(reason, error, AfterClose.NONE);
    }

    private void disableDualActive(
            @NonNull String reason,
            @Nullable Exception error,
            @NonNull AfterClose afterStandbyClose
    ) {
        dualDisabled = true;
        dualPairSupported = false;
        dualActiveMode = false;
        diagnostics.log("camera dual-active disabled: reason=" + reason
                + (error == null ? "" : ", error=" + error));
        closeWarmCaptureSession();
        CameraDevice warm = warmCameraDevice;
        warmCameraDevice = null;
        warmCameraSelection = null;
        // A standby open still in flight is superseded and closed on arrival.
        warmOpenRequest = null;
        if (warm != null && warm != cameraDevice) {
            closeDevice(warm, afterStandbyClose);
        } else if (afterStandbyClose == AfterClose.APPLY_REQUEST) {
            applyRepeatingRequest();
        }
    }

    private void createDualCaptureSessions() {
        CameraDevice activeDevice = cameraDevice;
        CameraDevice standbyDevice = warmCameraDevice;
        if (!dualActiveMode
                || activeDevice == null
                || standbyDevice == null
                || recordingSurface == null
                || secondaryRecordingSurface == null
                || captureSession != null
                || warmCaptureSession != null) {
            return;
        }
        activeDualSessionConfigured = false;
        warmDualSessionConfigured = false;
        try {
            captureSessionRequestedNs = SystemClock.elapsedRealtimeNanos();
            diagnostics.log("dual capture sessions requested: activeId="
                    + activeDevice.getId() + ", standbyId=" + standbyDevice.getId()
                    + ", input=" + recordingSize + ", fpsRange=" + activeFpsRange);
            activeDevice.createCaptureSession(
                    Arrays.asList(recordingSurface),
                    sessionCallback,
                    cameraHandler
            );
            standbyDevice.createCaptureSession(
                    Arrays.asList(secondaryRecordingSurface),
                    warmSessionCallback,
                    cameraHandler
            );
        } catch (CameraAccessException | IllegalArgumentException e) {
            fallbackFromDualMode("session request failed", e, false);
        }
    }

    private final CameraCaptureSession.StateCallback warmSessionCallback =
            new CameraCaptureSession.StateCallback() {
                @Override
                public void onConfigured(@NonNull CameraCaptureSession session) {
                    if (!active || !dualActiveMode || warmCameraDevice == null
                            || session.getDevice() != warmCameraDevice
                            || secondaryRecordingSurface == null
                            || warmCameraSelection == null) {
                        diagnostics.log("stale standby capture session ignored: id="
                                + session.getDevice().getId());
                        session.close();
                        return;
                    }
                    try {
                        warmCaptureSession = session;
                        warmRepeatingBuilder = createRepeatingRequestBuilder(
                                warmCameraDevice,
                                secondaryRecordingSurface,
                                warmCameraSelection,
                                false,
                                true
                        );
                        session.setRepeatingRequest(
                                warmRepeatingBuilder.build(),
                                captureCallback,
                                cameraHandler
                        );
                        warmDualSessionConfigured = true;
                        diagnostics.log("standby capture session configured: id="
                                + session.getDevice().getId()
                                + ", elapsedMs=" + elapsedMs(captureSessionRequestedNs));
                        completePendingDualSwitchIfReady();
                    } catch (Exception e) {
                        fallbackFromDualMode("standby request submission failed", e, true);
                    }
                }

                @Override
                public void onConfigureFailed(@NonNull CameraCaptureSession session) {
                    session.close();
                    if (!dualActiveMode || warmCameraDevice == null
                            || session.getDevice() != warmCameraDevice) {
                        return;
                    }
                    fallbackFromDualMode("standby session configuration failed", null, true);
                }

                @Override
                public void onClosed(@NonNull CameraCaptureSession session) {
                    if (warmCaptureSession == session) {
                        warmCaptureSession = null;
                        warmRepeatingBuilder = null;
                        warmDualSessionConfigured = false;
                    }
                }
            };

    private void fallbackFromDualMode(
            @NonNull String reason,
            @Nullable Exception error,
            boolean keepActiveSession
    ) {
        if (!dualActiveMode) return;
        diagnostics.log("camera dual-active fallback: reason=" + reason
                + ", keepActive=" + keepActiveSession
                + (error == null ? "" : ", error=" + error));
        dualActiveMode = false;
        dualPairSupported = false;
        dualDisabled = true;
        activeDualSessionConfigured = false;
        warmDualSessionConfigured = false;
        if (!keepActiveSession || captureSession == null) {
            closeAllAndReopen("DUAL_ACTIVE " + reason, error);
            return;
        }
        closeWarmCaptureSession();
        CameraDevice standby = warmCameraDevice;
        warmCameraDevice = null;
        warmCameraSelection = null;
        boolean continueSwitch = switchingCamera && pendingWarmSwitchFacing != null;
        if (standby != null) {
            closeDevice(
                    standby,
                    continueSwitch ? AfterClose.CONTINUE_SWITCH : AfterClose.NONE
            );
        } else if (continueSwitch) {
            continueSequentialSwitch();
        }
    }

    private void createCaptureSession() {
        CameraDevice device = cameraDevice;
        if (device == null || previewSurface == null || recordingSurface == null) return;
        try {
            captureSessionRequestedNs = SystemClock.elapsedRealtimeNanos();
            diagnostics.log("capture session requested: recording=" + recordingSize
                    + ", fpsRange=" + activeFpsRange);
            device.createCaptureSession(
                    Arrays.asList(recordingSurface),
                    sessionCallback,
                    cameraHandler
            );
        } catch (CameraAccessException | IllegalArgumentException e) {
            if (activeFrameRate == RoundVideoSession.FrameRate.FPS_60) {
                fallbackTo30Fps("60 fps session creation rejected", e);
            } else {
                reportError(e);
            }
        }
    }

    private final CameraCaptureSession.StateCallback sessionCallback =
            new CameraCaptureSession.StateCallback() {
                @Override
                public void onConfigured(@NonNull CameraCaptureSession session) {
                    if (!active || cameraDevice == null
                            || session.getDevice() != cameraDevice) {
                        diagnostics.log("stale capture session ignored: deviceId="
                                + session.getDevice().getId());
                        session.close();
                        return;
                    }
                    captureSession = session;
                    try {
                        activeFacing = selectedFacing;
                        repeatingBuilder = createRepeatingRequestBuilder(true);
                        boolean pendingDualSwitch = dualActiveMode
                                && pendingWarmSwitchFacing != null;
                        boolean wasSwitch = notifySwitchCompletion && !pendingDualSwitch;
                        if (glProcessor != null) {
                            // A synthetic frame of the previous flip can still reach the TextureView.
                            glProcessor.onCameraSessionConfigured(wasSwitch ? callback::onCameraSwitchFirstFrame : null);
                        }
                        submitRepeatingRequest();
                        if (!firstFrameReceived) {
                            cameraHandler.removeCallbacks(firstFrameTimeoutRunnable);
                            cameraHandler.postDelayed(
                                    firstFrameTimeoutRunnable,
                                    FIRST_FRAME_TIMEOUT_MS
                            );
                        } else {
                            // A first frame that raced a recovery was dropped with its session.
                            startRecordingAfterFirstFrame();
                        }
                        if (dualActiveMode) activeDualSessionConfigured = true;
                        if (!pendingDualSwitch) notifySwitchCompletion = false;
                        if (wasSwitch) switchingCamera = false;
                        diagnostics.log("capture session configured: facing=" + activeFacing
                                + ", fpsRange=" + activeFpsRange
                                + ", elapsedMs=" + elapsedMs(captureSessionRequestedNs)
                                + ", segmentElapsedMs=" + elapsedMs(segmentStartedNs)
                                + (wasSwitch ? ", switchPath=SEQUENTIAL"
                                + ", switchElapsedMs=" + elapsedMs(cameraSwitchStartedNs) : ""));
                        previewView.post(RoundVideoCameraController.this::updatePreviewTransform);
                        notifyConfigured(
                                new CameraInfo(
                                        cameraId,
                                        activeFacing,
                                        activeCameraResolution,
                                        activeFrameRate,
                                        recordingSize,
                                        minimumZoomRatio,
                                        maximumZoomRatio,
                                        isTorchAvailable()
                                ),
                                wasSwitch
                        );
                        if (pendingDualSwitch) {
                            completePendingDualSwitchIfReady();
                        } else if (requestedFacing != activeFacing) {
                            switchCameraIfNeeded(requestedFacing);
                        }
                    } catch (Exception e) {
                        if (dualActiveMode) {
                            fallbackFromDualMode("active request submission failed", e, false);
                        } else if (activeFrameRate == RoundVideoSession.FrameRate.FPS_60) {
                            fallbackTo30Fps("60 fps request submission rejected", e);
                        } else {
                            reportError(e);
                        }
                    }
                }

                @Override
                public void onConfigureFailed(@NonNull CameraCaptureSession session) {
                    session.close();
                    if (cameraDevice == null || session.getDevice() != cameraDevice) {
                        diagnostics.log("stale capture session configuration failure ignored: id="
                                + session.getDevice().getId());
                        return;
                    }
                    if (captureSession == session) {
                        captureSession = null;
                        repeatingBuilder = null;
                    }
                    if (!active || cameraDevice == null || stopping) {
                        diagnostics.log("stale capture session configuration failure ignored");
                        return;
                    }
                    if (dualActiveMode) {
                        fallbackFromDualMode(
                                "active session configuration failed",
                                null,
                                false
                        );
                        return;
                    }
                    if (activeFrameRate == RoundVideoSession.FrameRate.FPS_60) {
                        fallbackTo30Fps("60 fps session configuration failed", null);
                    } else {
                        reportError(new IllegalStateException(
                                "Camera capture session configuration failed"
                        ));
                    }
                }

                @Override
                public void onClosed(@NonNull CameraCaptureSession session) {
                    if (captureSession != session) return;
                    captureSession = null;
                    repeatingBuilder = null;
                    torchVerificationPending = false;
                    diagnostics.log("capture session closed");
                }
            };

    private void startRecordingAfterFirstFrame() {
        if (!active || stopping || (useCameraX ? !cameraXConfigured : captureSession == null)
                || recorder == null || recorder.isStarted()) return;
        Handler handler = cameraHandler;
        if (useCameraX && handler != null) handler.removeCallbacks(cameraXStartTimeout);
        try {
            RoundVideoCodecRecorder currentRecorder = recorder;
            commonStartRecorder = currentRecorder;
            if (handler != null) {
                handler.removeCallbacks(commonStartTimeoutRunnable);
                handler.postDelayed(commonStartTimeoutRunnable, COMMON_START_TIMEOUT_MS);
            }
            currentRecorder.startRecording(
                    () -> postToCameraThread(
                            () -> startVideoAfterAudioReady(currentRecorder)
                    ),
                    () -> postToCameraThread(
                            () -> announceRecordingStarted(currentRecorder)
                    )
            );
            diagnostics.log("first camera frame received; audio startup requested: segmentElapsedMs="
                    + elapsedMs(segmentStartedNs));
        } catch (RuntimeException e) {
            cancelCommonStartWait();
            reportError(e);
        }
    }

    private void startVideoAfterAudioReady(
            @NonNull RoundVideoCodecRecorder expectedRecorder
    ) {
        if (!active || stopping || recorder != expectedRecorder
                || (useCameraX ? !cameraXConfigured : captureSession == null) || glProcessor == null) {
            return;
        }
        try {
            glProcessor.startRecording(expectedRecorder.getTimeOriginNs());
            diagnostics.log("common A/V start armed; waiting for next camera frame: segmentElapsedMs="
                    + elapsedMs(segmentStartedNs));
        } catch (RuntimeException e) {
            cancelCommonStartWait();
            reportError(e);
        }
    }

    private void announceRecordingStarted(
            @NonNull RoundVideoCodecRecorder expectedRecorder
    ) {
        if (!active || stopping || recorder != expectedRecorder) return;
        cancelCommonStartWait();
        if (encoderFrameRate == 0) encoderFrameRate = expectedRecorder.getVideoFrameRate();
        diagnostics.log("common A/V start completed: segmentElapsedMs="
                + elapsedMs(segmentStartedNs));
        callback.onRecordingStarted();
    }

    private void postToCameraThread(@NonNull Runnable runnable) {
        Handler handler = cameraHandler;
        if (handler != null) handler.post(runnable);
    }

    private void cancelCommonStartWait() {
        Handler handler = cameraHandler;
        if (handler != null) handler.removeCallbacks(commonStartTimeoutRunnable);
        commonStartRecorder = null;
    }

    private void applyRepeatingRequest() {
        CameraCaptureSession session = captureSession;
        if (!active || session == null || cameraDevice == null) return;
        try {
            repeatingBuilder = createRepeatingRequestBuilder(false);
            submitRepeatingRequest();
        } catch (IllegalStateException e) {
            if (dualActiveMode) {
                fallbackFromDualMode("active repeating request rejected", e, false);
            } else {
                recoverFromClosedCamera(session, e);
            }
        } catch (CameraAccessException | IllegalArgumentException e) {
            if (dualActiveMode) {
                fallbackFromDualMode("active repeating request failed", e, false);
            } else if (activeFrameRate == RoundVideoSession.FrameRate.FPS_60) {
                fallbackTo30Fps("60 fps updated request rejected", e);
            } else {
                reportError(e);
            }
        }
    }

    private void recoverFromClosedCamera(
            @NonNull CameraCaptureSession session,
            @NonNull IllegalStateException error
    ) {
        if (!active || stopping || session != captureSession) {
            diagnostics.log("stale repeating request rejection ignored: " + error.getMessage());
            return;
        }

        diagnostics.log("repeating request rejected by closed camera; reopening device: "
                + error.getMessage());
        closeCaptureSession();
        CameraDevice device = cameraDevice;
        cameraDevice = null;
        if (device != null) {
            cameraCloseRequestedNs = SystemClock.elapsedRealtimeNanos();
            closeDevice(device, AfterClose.REOPEN);
        } else {
            openCameraIfReady();
        }
    }

    @NonNull
    private CaptureRequest.Builder createRepeatingRequestBuilder(boolean logConfiguration)
            throws CameraAccessException {
        CameraDevice device = cameraDevice;
        if (device == null || recordingSurface == null) {
            throw new IllegalStateException("Camera request surfaces are unavailable");
        }
        CameraSelection selection = captureSelection();
        return createRepeatingRequestBuilder(
                device,
                recordingSurface,
                selection,
                true,
                logConfiguration
        );
    }

    @NonNull
    private CaptureRequest.Builder createRepeatingRequestBuilder(
            @NonNull CameraDevice device,
            @NonNull Surface cameraInputSurface,
            @NonNull CameraSelection selection,
            boolean activeControls,
            boolean logConfiguration
    ) throws CameraAccessException {
        CaptureRequest.Builder builder = device.createCaptureRequest(CameraDevice.TEMPLATE_RECORD);
        builder.addTarget(cameraInputSurface);
        builder.set(CaptureRequest.CONTROL_MODE, CaptureRequest.CONTROL_MODE_AUTO);
        builder.set(
                CaptureRequest.CONTROL_CAPTURE_INTENT,
                CaptureRequest.CONTROL_CAPTURE_INTENT_VIDEO_RECORD
        );
        setContinuousVideoAf(builder, selection.characteristics);
        final int[] videoModes = selection.characteristics.get(
                CameraCharacteristics.CONTROL_AVAILABLE_VIDEO_STABILIZATION_MODES);
        final int[] opticalModes = selection.characteristics.get(
                CameraCharacteristics.LENS_INFO_AVAILABLE_OPTICAL_STABILIZATION);
        RoundStabilization mode = RoundStabilization.select(ChatsConfig.cameraStabilization.Bool(),
                app.heartgram.HeartGramPrefs.prefs().getBoolean("camera_ois_only", false),
                contains(videoModes, CaptureRequest.CONTROL_VIDEO_STABILIZATION_MODE_ON),
                contains(opticalModes, CaptureRequest.LENS_OPTICAL_STABILIZATION_MODE_ON));
        // TEMPLATE_RECORD may default to OIS. Don't stack it with regular digital stabilization.
        int videoMode = mode == RoundStabilization.VIDEO ? CaptureRequest.CONTROL_VIDEO_STABILIZATION_MODE_ON
                : CaptureRequest.CONTROL_VIDEO_STABILIZATION_MODE_OFF;
        int opticalMode = mode == RoundStabilization.OPTICAL ? CaptureRequest.LENS_OPTICAL_STABILIZATION_MODE_ON
                : CaptureRequest.LENS_OPTICAL_STABILIZATION_MODE_OFF;
        if (contains(videoModes, videoMode)) {
            builder.set(CaptureRequest.CONTROL_VIDEO_STABILIZATION_MODE, videoMode);
        }
        if (contains(opticalModes, opticalMode)) {
            builder.set(CaptureRequest.LENS_OPTICAL_STABILIZATION_MODE, opticalMode);
        }
        if (logConfiguration) diagnostics.log("stabilization requested: cameraId=" + selection.id + ", mode=" + mode);
        if (selection.fpsRange != null) {
            builder.set(CaptureRequest.CONTROL_AE_TARGET_FPS_RANGE, selection.fpsRange);
            if (logConfiguration) {
                diagnostics.log("capture FPS range selected: " + selection.fpsRange
                        + ", cameraId=" + selection.id
                        + ", active=" + activeControls);
            }
        }
        if (activeControls) {
            applyZoom(builder);
            applyTorch(builder);
            if (exposureIndex != 0 && exposure.supported()) {
                builder.set(CaptureRequest.CONTROL_AE_EXPOSURE_COMPENSATION, exposureIndex);
            }
        } else {
            int[] aeModes = selection.characteristics.get(
                    CameraCharacteristics.CONTROL_AE_AVAILABLE_MODES
            );
            if (contains(aeModes, CaptureRequest.CONTROL_AE_MODE_ON)) {
                builder.set(CaptureRequest.CONTROL_AE_MODE, CaptureRequest.CONTROL_AE_MODE_ON);
            }
            builder.set(CaptureRequest.FLASH_MODE, standbyTorchEnabled && selection == warmCameraSelection
                    && isStandbyTorchAvailable() ? CaptureRequest.FLASH_MODE_TORCH : CaptureRequest.FLASH_MODE_OFF);
        }
        requestGeneration++;
        builder.setTag(requestGeneration);
        if (torchVerificationPending) torchVerificationGeneration = requestGeneration;
        return builder;
    }

    private void submitRepeatingRequest() throws CameraAccessException {
        CameraCaptureSession session = captureSession;
        CaptureRequest.Builder builder = repeatingBuilder;
        if (session == null || builder == null) return;
        CaptureRequest request = builder.build();
        session.setRepeatingRequest(request, captureCallback, cameraHandler);
    }

    private final CameraCaptureSession.CaptureCallback stabilizationProbe =
            app.exteraless.camera.CameraDiagnostics.stabilizationProbe("Camera2");
    private final CameraCaptureSession.CaptureCallback captureCallback =
            new CameraCaptureSession.CaptureCallback() {
                @Override
                public void onCaptureCompleted(
                        @NonNull CameraCaptureSession session,
                        @NonNull CaptureRequest request,
                        @NonNull TotalCaptureResult result
                ) {
                    if (session != captureSession) return;
                    stabilizationProbe.onCaptureCompleted(session, request, result);
                    verifyTorchResult(request, result);
                    if (!diagnostics.isEnabled()) return;
                    Long timestampNs = result.get(CaptureResult.SENSOR_TIMESTAMP);
                    if (timestampNs == null || timestampNs <= captureFpsLastTimestampNs) return;
                    long callbackNs = SystemClock.elapsedRealtimeNanos();
                    if (captureFpsFirstTimestampNs == 0L) {
                        captureFpsFirstTimestampNs = timestampNs;
                        captureFrames = 1L;
                    } else {
                        recordCaptureSensorInterval(timestampNs - captureFpsLastTimestampNs);
                        captureFrames++;
                    }
                    if (captureLastCallbackNs != 0L) {
                        long callbackIntervalNs = callbackNs - captureLastCallbackNs;
                        captureCallbackIntervalCount++;
                        captureCallbackIntervalTotalNs += callbackIntervalNs;
                        captureCallbackIntervalMaximumNs = Math.max(
                                captureCallbackIntervalMaximumNs,
                                callbackIntervalNs
                        );
                    }
                    captureLastCallbackNs = callbackNs;
                    captureFpsLastTimestampNs = timestampNs;
                    long durationNs = timestampNs - captureFpsFirstTimestampNs;
                    if (durationNs < 3_000_000_000L) return;
                    float measuredFps = (captureFrames - 1L) * 1_000_000_000f / durationNs;
                    int expectedFps = activeFrameRate == null
                            ? 0
                            : activeFrameRate.getValue();
                    diagnostics.log("camera capture rate: measuredFps=" + measuredFps
                            + ", requestedFps=" + requestedFrameRate.getValue()
                            + ", activeFps=" + (expectedFps == 0 ? "unknown" : expectedFps)
                            + ", targetMet=" + (expectedFps == 0
                            || measuredFps >= expectedFps * 0.85f)
                            + ", fpsRange=" + activeFpsRange
                            + ", sensorIntervalMs={avg="
                            + averageMs(captureSensorIntervalTotalNs, captureSensorIntervalCount)
                            + ", min=" + nanosToMs(captureSensorIntervalMinimumNs)
                            + ", max=" + nanosToMs(captureSensorIntervalMaximumNs)
                            + ", jitter=" + standardDeviationMs(
                            captureSensorIntervalTotalNs,
                            captureSensorIntervalSquaredTotalNs,
                            captureSensorIntervalCount)
                            + "}, sensorGaps={over50ms=" + captureSensorGapsOver50Ms
                            + ", over100ms=" + captureSensorGapsOver100Ms
                            + "}, callbackIntervalMs={avg="
                            + averageMs(captureCallbackIntervalTotalNs, captureCallbackIntervalCount)
                            + ", max=" + nanosToMs(captureCallbackIntervalMaximumNs) + "}");
                    resetCaptureFpsMeasurement();
                    captureFpsFirstTimestampNs = timestampNs;
                    captureFpsLastTimestampNs = timestampNs;
                    captureFrames = 1L;
                    captureLastCallbackNs = callbackNs;
                }
            };

    private void verifyTorchResult(
            @NonNull CaptureRequest request,
            @NonNull TotalCaptureResult result
    ) {
        if (!torchVerificationPending) return;
        Object tag = request.getTag();
        if (!(tag instanceof Integer) || (Integer) tag != torchVerificationGeneration) return;
        torchVerificationFrames++;
        Integer resultMode = result.get(CaptureResult.FLASH_MODE);
        Integer flashState = result.get(CaptureResult.FLASH_STATE);
        boolean modeMatches = torchEnabled
                ? resultMode != null && resultMode == CaptureResult.FLASH_MODE_TORCH
                : resultMode == null || resultMode == CaptureResult.FLASH_MODE_OFF;
        boolean stateMatches = !torchEnabled
                || flashState == null
                || flashState == CaptureResult.FLASH_STATE_FIRED
                || flashState == CaptureResult.FLASH_STATE_PARTIAL;
        if (modeMatches && stateMatches) {
            diagnostics.log("torch result confirmed: enabled=" + torchEnabled
                    + ", resultMode=" + resultMode
                    + ", flashState=" + flashState
                    + ", frames=" + torchVerificationFrames
                    + ", retries=" + torchVerificationRetries);
            torchVerificationPending = false;
            return;
        }
        if (torchVerificationFrames == TORCH_VERIFICATION_RETRY_FRAME
                && torchVerificationRetries == 0) {
            torchVerificationRetries++;
            torchVerificationFrames = 0;
            diagnostics.log("torch result not applied; rebuilding request: enabled="
                    + torchEnabled
                    + ", resultMode=" + resultMode
                    + ", flashState=" + flashState);
            applyRepeatingRequest();
        } else if (torchVerificationFrames >= TORCH_VERIFICATION_FAILURE_FRAME) {
            diagnostics.log("torch result failed: enabled=" + torchEnabled
                    + ", resultMode=" + resultMode
                    + ", flashState=" + flashState
                    + ", retries=" + torchVerificationRetries);
            torchVerificationPending = false;
        }
    }

    private void recordPreviewInterval(long intervalNs) {
        previewIntervalCount++;
        previewIntervalTotalNs += intervalNs;
        previewIntervalSquaredTotalNs += (double) intervalNs * intervalNs;
        if (previewIntervalMinimumNs == 0L || intervalNs < previewIntervalMinimumNs) {
            previewIntervalMinimumNs = intervalNs;
        }
        previewIntervalMaximumNs = Math.max(previewIntervalMaximumNs, intervalNs);
        if (intervalNs > FRAME_GAP_WARNING_NS) previewGapsOver50Ms++;
        if (intervalNs > FRAME_GAP_SEVERE_NS) previewGapsOver100Ms++;
    }

    private void logPreviewFrameMetrics(long nowNs, long elapsedNs) {
        long timestampDurationNs = previewTimestampLastNs - previewTimestampFirstNs;
        float timestampFps = timestampDurationNs > 0L && previewTimestampFrames > 1L
                ? (previewTimestampFrames - 1L) * 1_000_000_000f / timestampDurationNs
                : 0f;
        diagnostics.log("preview frame delivery: callbackFps="
                + previewFrames * 1_000_000_000f / elapsedNs
                + ", timestampFps=" + timestampFps
                + ", callbackIntervalMs={avg="
                + averageMs(previewIntervalTotalNs, previewIntervalCount)
                + ", min=" + nanosToMs(previewIntervalMinimumNs)
                + ", max=" + nanosToMs(previewIntervalMaximumNs)
                + ", jitter=" + standardDeviationMs(
                previewIntervalTotalNs,
                previewIntervalSquaredTotalNs,
                previewIntervalCount)
                + "}, gaps={over50ms=" + previewGapsOver50Ms
                + ", over100ms=" + previewGapsOver100Ms
                + "}, nonMonotonicTimestamps=" + previewTimestampNonMonotonic
                + ", viewState={shown=" + previewView.isShown()
                + ", alpha=" + previewView.getAlpha()
                + ", windowVisibility=" + previewView.getWindowVisibility() + "}");
        resetPreviewFrameMetrics();
        previewFpsStartedNs = nowNs;
    }

    private void recordCaptureSensorInterval(long intervalNs) {
        captureSensorIntervalCount++;
        captureSensorIntervalTotalNs += intervalNs;
        captureSensorIntervalSquaredTotalNs += (double) intervalNs * intervalNs;
        if (captureSensorIntervalMinimumNs == 0L
                || intervalNs < captureSensorIntervalMinimumNs) {
            captureSensorIntervalMinimumNs = intervalNs;
        }
        captureSensorIntervalMaximumNs = Math.max(captureSensorIntervalMaximumNs, intervalNs);
        if (intervalNs > FRAME_GAP_WARNING_NS) captureSensorGapsOver50Ms++;
        if (intervalNs > FRAME_GAP_SEVERE_NS) captureSensorGapsOver100Ms++;
    }

    private boolean livePreviewFrameReported;

    private void resetPreviewFrameMetrics() {
        livePreviewFrameReported = false;
        previewFpsStartedNs = 0L;
        previewFrames = 0L;
        previewLastCallbackNs = 0L;
        previewLastTimestampNs = 0L;
        previewIntervalCount = 0L;
        previewIntervalTotalNs = 0L;
        previewIntervalSquaredTotalNs = 0d;
        previewIntervalMinimumNs = 0L;
        previewIntervalMaximumNs = 0L;
        previewGapsOver50Ms = 0L;
        previewGapsOver100Ms = 0L;
        previewTimestampFrames = 0L;
        previewTimestampFirstNs = 0L;
        previewTimestampLastNs = 0L;
        previewTimestampNonMonotonic = 0L;
    }

    private void applyZoom(@NonNull CaptureRequest.Builder builder) {
        // Zoom is applied only after dual-active ended, see applyZoomRequest().
        float ratio = dualActiveMode ? 1f : minimumZoomRatio + zoomProgress * (maximumZoomRatio - minimumZoomRatio);
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            Range<Float> range = characteristics == null
                    ? null
                    : characteristics.get(CameraCharacteristics.CONTROL_ZOOM_RATIO_RANGE);
            if (range != null) {
                builder.set(CaptureRequest.CONTROL_ZOOM_RATIO, clamp(ratio, range.getLower(), range.getUpper()));
                return;
            }
        }
        Rect activeArray = characteristics == null
                ? null
                : characteristics.get(CameraCharacteristics.SENSOR_INFO_ACTIVE_ARRAY_SIZE);
        if (activeArray == null) return;
        float cropRatio = Math.max(1f, ratio);
        int cropWidth = Math.max(1, Math.round(activeArray.width() / cropRatio));
        int cropHeight = Math.max(1, Math.round(activeArray.height() / cropRatio));
        int left = activeArray.centerX() - cropWidth / 2;
        int top = activeArray.centerY() - cropHeight / 2;
        zoomCropRect.set(left, top, left + cropWidth, top + cropHeight);
        builder.set(CaptureRequest.SCALER_CROP_REGION, zoomCropRect);
    }

    private void applyTorch(@NonNull CaptureRequest.Builder builder) {
        boolean enabled = torchEnabled && isTorchAvailable();
        int[] aeModes = characteristics == null
                ? null
                : characteristics.get(CameraCharacteristics.CONTROL_AE_AVAILABLE_MODES);
        if (contains(aeModes, CaptureRequest.CONTROL_AE_MODE_ON)) {
            builder.set(CaptureRequest.CONTROL_AE_MODE, CaptureRequest.CONTROL_AE_MODE_ON);
        }
        builder.set(
                CaptureRequest.FLASH_MODE,
                enabled
                        ? CaptureRequest.FLASH_MODE_TORCH
                        : CaptureRequest.FLASH_MODE_OFF
        );
        if (torchVerificationPending) {
            diagnostics.log("torch request configured: requested=" + torchEnabled
                    + ", applied=" + enabled
                    + ", aeMode=" + builder.get(CaptureRequest.CONTROL_AE_MODE)
                    + ", flashMode=" + builder.get(CaptureRequest.FLASH_MODE)
                    + ", cameraId=" + cameraId);
        }
    }

    private void selectCameraAndSizes(@NonNull RoundVideoSession.CameraFacing facing)
            throws CameraAccessException {
        CameraSelection cached = selectionForFacing(facing);
        if (cached != null) {
            applySelection(cached);
            diagnostics.log("camera outputs restored from cache: id=" + cached.id
                    + ", facing=" + facing
                    + ", recording=" + cached.recordingSize
                    + ", fps=" + cached.frameRate.getValue());
            return;
        }
        int requiredFacing = facing == RoundVideoSession.CameraFacing.FRONT
                ? CameraCharacteristics.LENS_FACING_FRONT
                : CameraCharacteristics.LENS_FACING_BACK;
        CameraCandidate fallbackCandidate = null;
        CameraCandidate selectedCandidate = null;
        for (String id : cameraManager.getCameraIdList()) {
            CameraCharacteristics candidate = cameraManager.getCameraCharacteristics(id);
            Integer candidateFacing = candidate.get(CameraCharacteristics.LENS_FACING);
            if (candidateFacing == null || candidateFacing != requiredFacing) continue;
            StreamConfigurationMap candidateMap = candidate.get(
                    CameraCharacteristics.SCALER_STREAM_CONFIGURATION_MAP
            );
            if (candidateMap == null) {
                diagnostics.log("camera candidate rejected: id=" + id + ", reason=no stream map");
                continue;
            }
            Size[] candidateSizes = candidateMap.getOutputSizes(SurfaceTexture.class);
            if (candidateSizes == null || candidateSizes.length == 0) {
                diagnostics.log("camera candidate rejected: id=" + id
                        + ", reason=no SurfaceTexture outputs");
                continue;
            }
            try {
                OutputPair regularPair = chooseOutputPair(
                        candidateSizes,
                        sensorAspectRatio(candidate),
                        outputResolution,
                        requestedCameraResolution
                );
                FrameRatePlan frameRatePlan = resolveFrameRate(
                        id,
                        candidate,
                        candidateMap,
                        candidateSizes,
                        regularPair
                );
                CameraCandidate cameraCandidate = new CameraCandidate(
                        id,
                        candidate,
                        candidateSizes,
                        regularPair,
                        frameRatePlan
                );
                diagnostics.log("camera candidate accepted: id=" + id
                        + ", facing=" + facing
                        + ", flashAvailable=" + hasFlashUnit(candidate)
                        + ", fps=" + frameRatePlan.frameRate.getValue()
                        + ", recording=" + frameRatePlan.outputPair.recording
                        + ", crop=" + frameRatePlan.outputPair.cropSize);
                if (fallbackCandidate == null
                        || isPreferredCameraCandidate(
                                cameraCandidate,
                                fallbackCandidate,
                                facing
                        )) {
                    fallbackCandidate = cameraCandidate;
                }
                if (requestedFrameRate == RoundVideoSession.FrameRate.FPS_30
                        || frameRatePlan.frameRate == requestedFrameRate) {
                    if (selectedCandidate == null
                            || isPreferredCameraCandidate(
                                    cameraCandidate,
                                    selectedCandidate,
                                    facing
                            )) {
                        selectedCandidate = cameraCandidate;
                    }
                }
            } catch (RuntimeException e) {
                diagnostics.log("camera candidate rejected: id=" + id
                        + ", reason=" + e);
            }
        }
        if (selectedCandidate == null || (facing == RoundVideoSession.CameraFacing.BACK
                && fallbackCandidate != null && CameraLensStops.supportsUltrawideZoom(fallbackCandidate.characteristics)
                && !CameraLensStops.supportsUltrawideZoom(selectedCandidate.characteristics))) {
            selectedCandidate = fallbackCandidate;
        }
        if (selectedCandidate == null) {
            throw new IllegalStateException("Requested camera is not available");
        }
        String selectedId = selectedCandidate.id;
        CameraCharacteristics selectedCharacteristics = selectedCandidate.characteristics;
        Size[] sizes = selectedCandidate.sizes;
        OutputPair regularPair = selectedCandidate.regularPair;
        FrameRatePlan frameRatePlan = selectedCandidate.frameRatePlan;
        OutputPair pair = frameRatePlan.outputPair;
        cameraId = selectedId;
        selectedFacing = facing;
        characteristics = selectedCharacteristics;
        activeFrameRate = frameRatePlan.frameRate;
        activeFpsRange = frameRatePlan.fpsRange;
        frameRateFallbackAttempted = false;
        regularFallbackPair = regularPair;
        resetCaptureFpsMeasurement();
        recordingSize = pair.recording;
        sourceCropSize = pair.cropSize;
        activeCameraResolution = pair.cameraResolution;
        minimumZoomRatio = readMinimumZoomRatio(selectedCharacteristics);
        maximumZoomRatio = readMaximumZoomRatio(selectedCharacteristics);
        long recordingMinFrameDurationNs = getMinimumFrameDurationNs(
                selectedCharacteristics,
                recordingSize
        );
        diagnostics.log("camera outputs selected: output=" + outputSize + "x" + outputSize
                + ", displayRotation=" + displayRotationDegrees()
                + ", cameraMode=" + activeCameraResolution
                + (activeCameraResolution != requestedCameraResolution
                ? " (fallback from " + requestedCameraResolution + ")" : "")
                + ", crop=" + sourceCropSize
                + ", recording=" + recordingSize
                + ", sensorAspect=" + sensorAspectRatio(selectedCharacteristics)
                + ", recordingMinFrameDurationNs=" + recordingMinFrameDurationNs
                + ", fps=" + activeFrameRate.getValue()
                + ", fpsRange=" + activeFpsRange
                + ", timestampSource="
                + (isCameraTimestampRealtime() ? "REALTIME" : "UNKNOWN")
                + (activeFrameRate != requestedFrameRate
                ? " (fallback from " + requestedFrameRate.getValue() + ")" : ""));
        logCameraConfigurationOnce(facing, selectedId, selectedCharacteristics, sizes);
        cacheSelection(captureSelection());
    }

    @Nullable
    private CameraSelection selectionForFacing(@NonNull RoundVideoSession.CameraFacing facing) {
        return facing == RoundVideoSession.CameraFacing.FRONT
                ? frontSelection
                : backSelection;
    }

    private void cacheSelection(@NonNull CameraSelection selection) {
        if (selection.facing == RoundVideoSession.CameraFacing.FRONT) {
            frontSelection = selection;
        } else {
            backSelection = selection;
        }
    }

    @NonNull
    private CameraSelection captureSelection() {
        return new CameraSelection(
                cameraId,
                selectedFacing,
                characteristics,
                recordingSize,
                sourceCropSize,
                activeCameraResolution,
                activeFrameRate,
                activeFpsRange,
                regularFallbackPair,
                minimumZoomRatio,
                maximumZoomRatio
        );
    }

    private void applySelection(@NonNull CameraSelection selection) {
        cameraId = selection.id;
        selectedFacing = selection.facing;
        characteristics = selection.characteristics;
        recordingSize = selection.recordingSize;
        sourceCropSize = selection.sourceCropSize;
        activeCameraResolution = selection.cameraResolution;
        activeFrameRate = selection.frameRate;
        activeFpsRange = selection.fpsRange;
        regularFallbackPair = selection.regularFallbackPair;
        minimumZoomRatio = selection.minimumZoomRatio;
        maximumZoomRatio = selection.maximumZoomRatio;
        frameRateFallbackAttempted = false;
        resetCaptureFpsMeasurement();
    }

    private void initializeZoomForSelectedCamera() {
        exposureIndex = 0;
        Range<Integer> rangeEv = characteristics == null ? null : characteristics.get(CameraCharacteristics.CONTROL_AE_COMPENSATION_RANGE);
        android.util.Rational step = characteristics == null ? null : characteristics.get(CameraCharacteristics.CONTROL_AE_COMPENSATION_STEP);
        exposure = rangeEv == null || step == null ? RoundExposure.NONE
                : new RoundExposure(rangeEv.getLower(), rangeEv.getUpper(), step.floatValue());
        if (zoomFacing == selectedFacing) return;
        zoomFacing = selectedFacing;
        float range = maximumZoomRatio - minimumZoomRatio;
        float ratio = RoundVideoSession.defaultZoomRatio(selectedFacing, minimumZoomRatio, maximumZoomRatio);
        zoomProgress = range > 0f ? (ratio - minimumZoomRatio) / range : 0f;
    }

    private void prepareDualActiveSupport() {
        // Keep the entire camera bandwidth for the selected lens at 60 FPS.
        if (requestedFrameRate == RoundVideoSession.FrameRate.FPS_60) return;
        // Concurrent capture always starts at 1x. Use the actual crop from the first frame.
        float ratio = minimumZoomRatio + zoomProgress * (maximumZoomRatio - minimumZoomRatio);
        if (dualDisabled || !DualCameraView.roundDualAvailableStatic(context)
                || ChatsConfig.startWithWideAngleCamera.Bool()
                || Math.abs(ratio - 1f) > 0.01f) {
            return;
        }
        if (dualPairSupported) {
            dualActiveMode = true;
            return;
        }
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) {
            dualDisabled = true;
            diagnostics.log("camera dual-active capability: supported=false, reason=API<30");
            return;
        }
        if (isSamsungExynos()) {
            dualDisabled = true;
            diagnostics.log("camera dual-active capability: supported=false, reason=Samsung Exynos");
            return;
        }
        CameraSelection initial = captureSelection();
        RoundVideoSession.CameraFacing otherFacing = initial.facing
                == RoundVideoSession.CameraFacing.FRONT
                ? RoundVideoSession.CameraFacing.BACK
                : RoundVideoSession.CameraFacing.FRONT;
        try {
            selectCameraAndSizes(otherFacing);
            CameraSelection other = captureSelection();
            dualPairSupported = isConcurrentPair(initial.id, other.id);
            if (!dualPairSupported && context.getPackageManager().hasSystemFeature(PackageManager.FEATURE_CAMERA_CONCURRENT)) {
                // some HALs (the emulator's) stream both cameras without listing the pair: tried as the stories' dual
                // camera does, a failing open falls back to one camera
                diagnostics.log("camera dual-active pair not advertised, trying: concurrentSets="
                        + cameraManager.getConcurrentCameraIds());
                dualPairSupported = true;
            }
            if (dualPairSupported && !isDualConfigurationCompatible(initial, other)) {
                dualPairSupported = false;
                diagnostics.log("camera dual-active capability rejected: incompatible frame rate, "
                        + "first=" + initial.recordingSize + "/" + initial.sourceCropSize
                        + ", second=" + other.recordingSize + "/" + other.sourceCropSize
                        + ", firstFps=" + initial.frameRate.getValue()
                        + ", secondFps=" + other.frameRate.getValue());
            }
            if (!dualPairSupported) dualDisabled = true;
            dualActiveMode = dualPairSupported;
            diagnostics.log("camera dual-active capability: supported="
                    + dualPairSupported
                    + ", pair=" + initial.id + "+" + other.id
                    + (dualPairSupported ? "" : ", reason=pair not advertised"));
        } catch (Exception e) {
            dualDisabled = true;
            diagnostics.log("camera dual-active capability unavailable: " + e);
        } finally {
            applySelection(initial);
        }
    }

    /**
     * The Exynos ISP driver (fimc_is) panics the kernel when a logical rear camera switches
     * physical sensors after the concurrent front camera was closed (bug 68614).
     */
    private static boolean isSamsungExynos() {
        if (!"samsung".equalsIgnoreCase(Build.MANUFACTURER)) return false;
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            return "Samsung".equalsIgnoreCase(Build.SOC_MANUFACTURER);
        }
        String hardware = Build.HARDWARE == null ? "" : Build.HARDWARE.toLowerCase(Locale.US);
        return hardware.contains("exynos") || hardware.startsWith("s5e")
                || hardware.startsWith("universal");
    }

    /**
     * Concurrent streaming is only guaranteed at regular frame rates: the Pixel 11 HAL fails
     * both devices with CAMERA_DEVICE or hangs the camera service when the pair streams at
     * 60 fps (bug 68725).
     */
    private static boolean isDualConfigurationCompatible(
            @NonNull CameraSelection first,
            @NonNull CameraSelection second
    ) {
        return first.frameRate == second.frameRate
                && first.frameRate != RoundVideoSession.FrameRate.FPS_60;
    }

    private boolean isConcurrentPair(@NonNull String first, @NonNull String second)
            throws CameraAccessException {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) return false;
        Set<Set<String>> concurrentSets = cameraManager.getConcurrentCameraIds();
        for (Set<String> ids : concurrentSets) {
            if (ids.contains(first) && ids.contains(second)) return true;
        }
        return false;
    }

    private float readMinimumZoomRatio(@NonNull CameraCharacteristics cameraCharacteristics) {
        float minimum = 1f;
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            Range<Float> range = cameraCharacteristics.get(CameraCharacteristics.CONTROL_ZOOM_RATIO_RANGE);
            if (range != null && range.getLower() != null && range.getLower() > 0f) {
                minimum = Math.min(1f, range.getLower());
            }
        }
        return minimum;
    }

    private float readMaximumZoomRatio(@NonNull CameraCharacteristics cameraCharacteristics) {
        float maximum = 1f;
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            Range<Float> range = cameraCharacteristics.get(CameraCharacteristics.CONTROL_ZOOM_RATIO_RANGE);
            if (range != null) maximum = range.getUpper();
        } else {
            Float value = cameraCharacteristics.get(CameraCharacteristics.SCALER_AVAILABLE_MAX_DIGITAL_ZOOM);
            if (value != null) maximum = value;
        }
        return clamp(maximum, 1f, MAXIMUM_UI_ZOOM_RATIO);
    }

    private boolean isTorchAvailable() {
        return activeFacing == RoundVideoSession.CameraFacing.BACK
                && characteristics != null
                && hasFlashUnit(characteristics);
    }

    private boolean isCameraTimestampRealtime() {
        return isCameraTimestampRealtime(characteristics);
    }

    private static boolean isCameraTimestampRealtime(
            @Nullable CameraCharacteristics cameraCharacteristics
    ) {
        if (cameraCharacteristics == null) return false;
        Integer source = cameraCharacteristics.get(
                CameraCharacteristics.SENSOR_INFO_TIMESTAMP_SOURCE
        );
        return source != null
                && source == CameraCharacteristics.SENSOR_INFO_TIMESTAMP_SOURCE_REALTIME;
    }

    private static boolean isPreferredCameraCandidate(
            @NonNull CameraCandidate candidate,
            @NonNull CameraCandidate current,
            @NonNull RoundVideoSession.CameraFacing facing
    ) {
        if (facing != RoundVideoSession.CameraFacing.BACK) return false;
        boolean candidateUltrawide = CameraLensStops.supportsUltrawideZoom(candidate.characteristics);
        boolean currentUltrawide = CameraLensStops.supportsUltrawideZoom(current.characteristics);
        if (candidateUltrawide != currentUltrawide) return candidateUltrawide;
        return hasFlashUnit(candidate.characteristics) && !hasFlashUnit(current.characteristics);
    }

    private static boolean hasFlashUnit(@NonNull CameraCharacteristics characteristics) {
        return Boolean.TRUE.equals(
                characteristics.get(CameraCharacteristics.FLASH_INFO_AVAILABLE)
        );
    }

    private void setContinuousVideoAf(@NonNull CaptureRequest.Builder builder) {
        setContinuousVideoAf(builder, characteristics);
    }

    private static void setContinuousVideoAf(
            @NonNull CaptureRequest.Builder builder,
            @Nullable CameraCharacteristics cameraCharacteristics
    ) {
        int[] modes = cameraCharacteristics == null
                ? null
                : cameraCharacteristics.get(CameraCharacteristics.CONTROL_AF_AVAILABLE_MODES);
        if (contains(modes, CaptureRequest.CONTROL_AF_MODE_CONTINUOUS_VIDEO)) {
            builder.set(CaptureRequest.CONTROL_AF_MODE, CaptureRequest.CONTROL_AF_MODE_CONTINUOUS_VIDEO);
        }
    }

    @NonNull
    private FrameRatePlan resolveFrameRate(
            @NonNull String id,
            @NonNull CameraCharacteristics cameraCharacteristics,
            @NonNull StreamConfigurationMap map,
            @NonNull Size[] sizes,
            @NonNull OutputPair regularPair
    ) {
        Range<Integer>[] ranges = cameraCharacteristics.get(
                CameraCharacteristics.CONTROL_AE_AVAILABLE_TARGET_FPS_RANGES
        );
        // A slower front camera must not cap a recording started on the back lens.
        // Once the encoder starts at 30, later segments must stay within its budget.
        if (requestedFrameRate == RoundVideoSession.FrameRate.FPS_30 || force30Fps || encoderFrameRate == 30) {
            Range<Integer> range = findBestFpsRange(ranges, 30);
            diagnostics.log("fps selection: id=" + id
                    + ", requested=" + requestedFrameRate.getValue()
                    + ", mode=REGULAR, range=" + range
                    + (force30Fps ? ", reason=session-wide fallback" : ""));
            return new FrameRatePlan(
                    RoundVideoSession.FrameRate.FPS_30,
                    range,
                    regularPair
            );
        }
        final int targetFps = requestedFrameRate.getValue();
        Range<Integer> normalRange = findBestFpsRange(ranges, targetFps);
        if (normalRange != null) {
            Size[] fastSizes = filterSizesForFrameRate(map, sizes, targetFps);
            try {
                OutputPair pair = chooseOutputPair(
                        fastSizes,
                        sensorAspectRatio(cameraCharacteristics),
                        outputResolution,
                        requestedCameraResolution
                );
                diagnostics.log("fps selection: id=" + id
                        + ", requested=" + targetFps
                        + ", mode=REGULAR, range=" + normalRange
                        + ", compatibleSizes=" + Arrays.toString(fastSizes));
                return new FrameRatePlan(
                        RoundVideoSession.FrameRate.FPS_60,
                        normalRange,
                        pair
                );
            } catch (RuntimeException e) {
                diagnostics.log("fps selection: id=" + id
                        + ", regular " + targetFps + " fps rejected: no compatible output pair"
                        + ", compatibleSizes=" + Arrays.toString(fastSizes));
            }
        } else {
            diagnostics.log("fps selection: id=" + id
                    + ", regular " + targetFps + " fps rejected: advertisedRanges="
                    + Arrays.toString(ranges));
        }

        Range<Integer> fallbackRange = findBestFpsRange(ranges, 30);
        diagnostics.log("fps selection: id=" + id
                + ", requested=" + targetFps
                + ", fallback=30, range=" + fallbackRange);
        return new FrameRatePlan(
                RoundVideoSession.FrameRate.FPS_30,
                fallbackRange,
                regularPair
        );
    }

    private static boolean supportsFrameDuration(
            @NonNull StreamConfigurationMap map,
            @NonNull Size size,
            int targetFps
    ) {
        long minimumDurationNs = map.getOutputMinFrameDuration(SurfaceTexture.class, size);
        // Camera HALs commonly round 1/60 s up to 16,666,667 ns.
        return minimumDurationNs <= (1_000_000_000L + targetFps - 1) / targetFps;
    }

    private static long getMinimumFrameDurationNs(
            @NonNull CameraCharacteristics cameraCharacteristics,
            @NonNull Size size
    ) {
        StreamConfigurationMap map = cameraCharacteristics.get(
                CameraCharacteristics.SCALER_STREAM_CONFIGURATION_MAP
        );
        if (map == null) return -1L;
        try {
            return map.getOutputMinFrameDuration(SurfaceTexture.class, size);
        } catch (RuntimeException e) {
            return -1L;
        }
    }

    private void fallbackTo30Fps(
            @NonNull String reason,
            @Nullable Exception error
    ) {
        if (recorder != null && recorder.isStarted()) {
            reportError(new IllegalStateException(
                    "Unable to apply 30 fps fallback after recording started: " + reason,
                    error
            ));
            return;
        }
        if (frameRateFallbackAttempted) {
            reportError(error != null
                    ? error
                    : new IllegalStateException("30 fps fallback session failed"));
            return;
        }
        frameRateFallbackAttempted = true;
        force30Fps = true;
        closeCaptureSession();
        OutputPair pair = regularFallbackPair;
        if (pair == null) {
            reportError(new IllegalStateException("Regular camera fallback is unavailable", error));
            return;
        }
        activeFrameRate = RoundVideoSession.FrameRate.FPS_30;
        Range<Integer>[] ranges = characteristics == null
                ? null
                : characteristics.get(CameraCharacteristics.CONTROL_AE_AVAILABLE_TARGET_FPS_RANGES);
        activeFpsRange = findBestFpsRange(ranges, 30);
        recordingSize = pair.recording;
        sourceCropSize = pair.cropSize;
        activeCameraResolution = pair.cameraResolution;
        frontSelection = null;
        backSelection = null;
        disableDualActive("frame-rate fallback changed stream configuration", error);
        if (glProcessor != null) {
            glProcessor.stop();
            glProcessor = null;
        }
        if (recorder != null) {
            recorder.stop();
            recorder = null;
        }
        recordingSurface = null;
        try {
            createRecordingPipeline();
        } catch (Exception pipelineError) {
            reportError(pipelineError);
            return;
        }
        resetCaptureFpsMeasurement();
        diagnostics.log("60 fps fallback: reason=" + reason
                + (error == null ? "" : ", error=" + error)
                + ", recording=" + recordingSize
                + ", crop=" + sourceCropSize
                + ", fpsRange=" + activeFpsRange);
        Handler handler = cameraHandler;
        if (active && handler != null) handler.post(this::createCaptureSession);
    }

    /** Prefer steady capture. If fixed FPS is missing, minimize exposure-driven drops. */
    @Nullable
    private static Range<Integer> findBestFpsRange(
            @Nullable Range<Integer>[] ranges, int targetFps
    ) {
        if (ranges == null) return null;
        Range<Integer> best = null;
        for (Range<Integer> range : ranges) {
            if (!range.contains(targetFps)) continue;
            if (range.getLower() == targetFps && range.getUpper() == targetFps) return range;
            if (best == null || range.getUpper() < best.getUpper()
                    || range.getUpper().equals(best.getUpper()) && range.getLower() > best.getLower()) {
                best = range;
            }
        }
        return best;
    }

    @NonNull
    private static Size[] filterSizesForFrameRate(
            @NonNull StreamConfigurationMap map,
            @NonNull Size[] sizes,
            int targetFps
    ) {
        ArrayList<Size> result = new ArrayList<>(sizes.length);
        for (Size size : sizes) {
            if (supportsFrameDuration(map, size, targetFps)) result.add(size);
        }
        return result.toArray(new Size[0]);
    }

    private void resetCaptureFpsMeasurement() {
        captureFpsFirstTimestampNs = 0L;
        captureFpsLastTimestampNs = 0L;
        captureFrames = 0L;
        captureLastCallbackNs = 0L;
        captureSensorIntervalCount = 0L;
        captureSensorIntervalTotalNs = 0L;
        captureSensorIntervalSquaredTotalNs = 0d;
        captureSensorIntervalMinimumNs = 0L;
        captureSensorIntervalMaximumNs = 0L;
        captureSensorGapsOver50Ms = 0L;
        captureSensorGapsOver100Ms = 0L;
        captureCallbackIntervalCount = 0L;
        captureCallbackIntervalTotalNs = 0L;
        captureCallbackIntervalMaximumNs = 0L;
    }

    private static float averageMs(long totalNs, long count) {
        return count == 0L ? 0f : totalNs / (float) count / 1_000_000f;
    }

    private static float nanosToMs(long valueNs) {
        return valueNs / 1_000_000f;
    }

    private static float standardDeviationMs(long totalNs, double squaredTotalNs, long count) {
        if (count == 0L) return 0f;
        double averageNs = totalNs / (double) count;
        double varianceNs = Math.max(0d, squaredTotalNs / count - averageNs * averageNs);
        return (float) (Math.sqrt(varianceNs) / 1_000_000d);
    }

    private void updatePreviewTransform() {
        if (!previewTransformEnabled) return;
        // The GL processor renders the preview already cropped and oriented.
        previewView.setTransform(new Matrix());
        int rotation = displayRotationDegrees();
        if (rotation != appliedDisplayRotation) postToCameraThread(this::applyDisplayRotation);
    }

    /** Rotation of the display from the device's natural orientation, in degrees. */
    private int displayRotationDegrees() {
        Display display = previewView.getDisplay();
        if (display == null) return 0;
        switch (display.getRotation()) {
            case Surface.ROTATION_90:
                return 90;
            case Surface.ROTATION_180:
                return 180;
            case Surface.ROTATION_270:
                return 270;
            default:
                return 0;
        }
    }

    private void applyDisplayRotation() {
        int rotation = displayRotationDegrees();
        if (rotation == appliedDisplayRotation || glProcessor == null) return;
        appliedDisplayRotation = rotation;
        glProcessor.setDisplayRotation(rotation);
        diagnostics.log("display rotation applied: degrees=" + rotation);
    }

    private void releaseCameraXSegment() {
        if (useCameraX) {
            ++cameraXGeneration;
            cameraXConfigured = cameraXOpening = false;
            cameraXPendingZoomRatio = Float.NaN;
            cameraXActiveInput = cameraXStandbyInput = null;
            if (cameraXPendingStandby != null) {
                cameraXPendingStandby.willNotProvideSurface();
                cameraXPendingStandby = null;
            }
            Handler handler = cameraHandler;
            if (handler != null) handler.removeCallbacks(cameraXStartTimeout);
            mainHandler.post(this::closeCameraXOnMainThread);
        }
    }

    private void closeDevices(@NonNull ArrayList<CameraDevice> devices) {
        if (devices.isEmpty()) return;
        cameraCloseRequestedNs = SystemClock.elapsedRealtimeNanos();
        diagnostics.log("closing camera devices: count=" + devices.size());
        for (CameraDevice device : devices) {
            closeDevice(device, AfterClose.NONE);
        }
    }

    /** Stops the capture sessions, the GL processor and the surfaces; returns the devices still to be closed. */
    private ArrayList<CameraDevice> releaseSessionsAndSurfaces() {
        // Pause releases a segment without releasing the recorder. CameraX must
        // stop here too, or the next segment sees an already configured camera.
        releaseCameraXSegment();
        cancelCommonStartWait();
        Handler handler = cameraHandler;
        if (handler != null) handler.removeCallbacks(firstFrameTimeoutRunnable);
        switchingCamera = false;
        afterClose = AfterClose.NONE;
        // Opens still in flight are superseded: their devices are closed when they arrive.
        mainOpenRequest = null;
        warmOpenRequest = null;
        previewTransformEnabled = false;
        notifySwitchCompletion = false;
        repeatingBuilder = null;
        torchVerificationPending = false;
        pendingWarmSwitchFacing = null;
        closeCaptureSession();
        closeWarmCaptureSession();
        cameraDevice = null;
        warmCameraDevice = null;
        warmCameraSelection = null;
        final ArrayList<CameraDevice> devices = new ArrayList<>(ownedDevices);
        if (glProcessor != null) {
            glProcessor.stop();
            glProcessor = null;
        }
        if (previewSurface != null) {
            previewSurface.release();
            previewSurface = null;
        }
        recordingSurface = null;
        secondaryRecordingSurface = null;
        dualActiveMode = false;
        activeDualSessionConfigured = false;
        warmDualSessionConfigured = false;
        activeInputSecondary = false;
        return devices;
    }

    private void closeCaptureSession() {
        if (captureSession != null) {
            captureSession.close();
            captureSession = null;
        }
        repeatingBuilder = null;
    }

    private void closeWarmCaptureSession() {
        if (warmCaptureSession != null) {
            warmCaptureSession.close();
            warmCaptureSession = null;
        }
        warmRepeatingBuilder = null;
        warmDualSessionConfigured = false;
    }

    private void reportError(@NonNull Exception error) {
        diagnostics.error("camera error", error);
        callback.onError(error);
    }

    /**
     * Losing the camera after recording started, for example on eviction when the host goes to
     * the background, ends only the active segment so the recorded part can still be previewed.
     */
    private void reportCameraLoss(@NonNull Exception error) {
        if (recorder == null || !recorder.isStarted()) {
            reportError(error);
            return;
        }
        Perf.roundEvent(Perf.RoundEvent.CAMERA_LOSS);
        diagnostics.error("camera lost while recording", error);
        callback.onSegmentInterrupted(error);
    }

    private void logCameraConfigurationOnce(
            @NonNull RoundVideoSession.CameraFacing facing,
            @NonNull String id,
            @NonNull CameraCharacteristics cameraCharacteristics,
            @NonNull Size[] sizes
    ) {
        if (facing == RoundVideoSession.CameraFacing.FRONT) {
            if (frontConfigurationLogged) return;
            frontConfigurationLogged = true;
        } else {
            if (backConfigurationLogged) return;
            backConfigurationLogged = true;
        }
        Integer hardwareLevel = cameraCharacteristics.get(
                CameraCharacteristics.INFO_SUPPORTED_HARDWARE_LEVEL
        );
        Integer sensorOrientation = cameraCharacteristics.get(
                CameraCharacteristics.SENSOR_ORIENTATION
        );
        Range<Integer>[] fpsRanges = cameraCharacteristics.get(
                CameraCharacteristics.CONTROL_AE_AVAILABLE_TARGET_FPS_RANGES
        );
        int[] aeModes = cameraCharacteristics.get(
                CameraCharacteristics.CONTROL_AE_AVAILABLE_MODES
        );
        Boolean flashAvailable = cameraCharacteristics.get(
                CameraCharacteristics.FLASH_INFO_AVAILABLE
        );
        Rect activeArray = cameraCharacteristics.get(
                CameraCharacteristics.SENSOR_INFO_ACTIVE_ARRAY_SIZE
        );
        diagnostics.log("camera capabilities: id=" + id
                + ", facing=" + facing
                + ", hardwareLevel=" + hardwareLevelName(hardwareLevel)
                + ", sensorOrientation=" + sensorOrientation
                + ", activeArray=" + activeArray
                + ", flashAvailable=" + flashAvailable
                + ", aeModes=" + Arrays.toString(aeModes)
                + ", fpsRanges=" + Arrays.toString(fpsRanges)
                + ", outputSizes=" + Arrays.toString(sizes));
    }

    @NonNull
    private static String hardwareLevelName(@Nullable Integer level) {
        if (level == null) return "unknown";
        if (level == CameraCharacteristics.INFO_SUPPORTED_HARDWARE_LEVEL_LEGACY) return "LEGACY";
        if (level == CameraCharacteristics.INFO_SUPPORTED_HARDWARE_LEVEL_LIMITED) return "LIMITED";
        if (level == CameraCharacteristics.INFO_SUPPORTED_HARDWARE_LEVEL_FULL) return "FULL";
        if (level == CameraCharacteristics.INFO_SUPPORTED_HARDWARE_LEVEL_3) return "LEVEL_3";
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P
                && level == CameraCharacteristics.INFO_SUPPORTED_HARDWARE_LEVEL_EXTERNAL) {
            return "EXTERNAL";
        }
        return String.valueOf(level);
    }

    @NonNull
    private static String cameraErrorName(int error) {
        switch (error) {
            case CameraDevice.StateCallback.ERROR_CAMERA_IN_USE:
                return "CAMERA_IN_USE";
            case CameraDevice.StateCallback.ERROR_MAX_CAMERAS_IN_USE:
                return "MAX_CAMERAS_IN_USE";
            case CameraDevice.StateCallback.ERROR_CAMERA_DISABLED:
                return "CAMERA_DISABLED";
            case CameraDevice.StateCallback.ERROR_CAMERA_DEVICE:
                return "CAMERA_DEVICE";
            case CameraDevice.StateCallback.ERROR_CAMERA_SERVICE:
                return "CAMERA_SERVICE";
            default:
                return "UNKNOWN";
        }
    }

    private static long elapsedMs(long startedNs) {
        return startedNs == 0
                ? -1
                : (SystemClock.elapsedRealtimeNanos() - startedNs) / 1_000_000L;
    }

    /**
     * Picks the single camera stream the GL processor crops the square from. Within a tier every
     * size whose short side fits the crop is a candidate; the one whose centre square keeps the
     * widest field of view wins. A stream wider than the sensor (16:9 off a 4:3 sensor) loses
     * rows top and bottom, and a short side above the crop loses the oversize, so a 4:3 or square
     * stream whose short side equals the crop keeps the whole sensor height, like the old
     * recorder did. Ties go to the smaller stream.
     */
    @NonNull
    private static OutputPair chooseOutputPair(
            @NonNull Size[] sizes,
            float sensorAspectRatio,
            @NonNull RoundVideoSession.OutputResolution outputResolution,
            @NonNull RoundVideoSession.CameraResolution requestedResolution
    ) {
        int preferredCrop = getSourceCropSize(outputResolution, requestedResolution);
        OutputPair preferred = chooseTierPair(
                sizes,
                sensorAspectRatio,
                preferredCrop,
                requestedResolution
        );
        if (preferred != null) return preferred;

        if (outputResolution == RoundVideoSession.OutputResolution.P360
                && requestedResolution == RoundVideoSession.CameraResolution.MEDIUM) {
            OutputPair mediumFallback = chooseTierPair(
                    sizes,
                    sensorAspectRatio,
                    480,
                    RoundVideoSession.CameraResolution.MEDIUM
            );
            if (mediumFallback != null) return mediumFallback;
        }

        int lowCrop = outputResolution.getSize();
        if (requestedResolution != RoundVideoSession.CameraResolution.LOW) {
            OutputPair low = chooseTierPair(
                    sizes,
                    sensorAspectRatio,
                    lowCrop,
                    RoundVideoSession.CameraResolution.LOW
            );
            if (low != null) return low;
        }

        Size recording = chooseFallbackRecordingSize(sizes, outputResolution.getSize());
        int cropSize = Math.min(shortSide(recording), MAXIMUM_SOURCE_SHORT_SIDE);
        return new OutputPair(
                recording,
                RoundVideoSession.CameraResolution.LOW,
                cropSize
        );
    }

    @Nullable
    private static OutputPair chooseTierPair(
            @NonNull Size[] sizes,
            float sensorAspectRatio,
            int cropSize,
            @NonNull RoundVideoSession.CameraResolution resolution
    ) {
        OutputPair best = null;
        float bestCoverage = 0f;
        for (Size recording : sizes) {
            if (!isValidTierSize(recording, cropSize)) continue;
            float coverage = squareFieldCoverage(recording, cropSize, sensorAspectRatio);
            if (best == null
                    || coverage > bestCoverage
                    || coverage == bestCoverage && area(recording) < area(best.recording)) {
                best = new OutputPair(recording, resolution, cropSize);
                bestCoverage = coverage;
            }
        }
        return best;
    }

    /**
     * Fraction of the sensor's short side that the centre {@code cropSize} square of
     * {@code stream} covers. Camera2 crops a stream to its own aspect ratio inside the crop
     * region, so a stream wider than the sensor keeps only {@code sensorAspect / streamAspect}
     * of the sensor height; a narrower or square stream keeps all of it.
     */
    private static float squareFieldCoverage(
            @NonNull Size stream,
            int cropSize,
            float sensorAspectRatio
    ) {
        float streamAspect = Math.max(stream.getWidth(), stream.getHeight())
                / (float) shortSide(stream);
        float heightFraction = Math.min(1f, sensorAspectRatio / streamAspect);
        return heightFraction * cropSize / shortSide(stream);
    }

    /** Long side over short side of the active sensor area; 4:3 when unknown. */
    private static float sensorAspectRatio(@Nullable CameraCharacteristics cameraCharacteristics) {
        Rect activeArray = cameraCharacteristics == null
                ? null
                : cameraCharacteristics.get(CameraCharacteristics.SENSOR_INFO_ACTIVE_ARRAY_SIZE);
        if (activeArray == null || activeArray.width() <= 0 || activeArray.height() <= 0) {
            return 4f / 3f;
        }
        return Math.max(activeArray.width(), activeArray.height())
                / (float) Math.min(activeArray.width(), activeArray.height());
    }

    @NonNull
    private static Size chooseFallbackRecordingSize(@NonNull Size[] sizes, int outputSize) {
        Size best = null;
        for (Size size : sizes) {
            if (!isWithinAbsoluteLimit(size) || shortSide(size) < outputSize) continue;
            if (best == null || area(size) < area(best)) best = size;
        }
        if (best != null) return best;
        for (Size size : sizes) {
            if (!isWithinAbsoluteLimit(size)) continue;
            if (best == null
                    || shortSide(size) > shortSide(best)
                    || shortSide(size) == shortSide(best) && area(size) < area(best)) {
                best = size;
            }
        }
        if (best != null) return best;
        throw new IllegalStateException("Camera has no output at or below the bandwidth cap");
    }

    private static int getSourceCropSize(
            @NonNull RoundVideoSession.OutputResolution outputResolution,
            @NonNull RoundVideoSession.CameraResolution cameraResolution
    ) {
        if (cameraResolution == RoundVideoSession.CameraResolution.LOW) {
            return outputResolution.getSize();
        }
        if (outputResolution == RoundVideoSession.OutputResolution.P480) {
            return cameraResolution == RoundVideoSession.CameraResolution.HIGH ? 960 : 720;
        }
        return cameraResolution == RoundVideoSession.CameraResolution.HIGH ? 720 : 540;
    }

    private static boolean isValidTierSize(@NonNull Size size, int cropSize) {
        int maximumShortSide = cropSize
                + cropSize * MAXIMUM_CROP_OVERSIZE_PERCENT / 100;
        int maximumLongSide = Math.min(MAXIMUM_SOURCE_LONG_SIDE, cropSize * 2);
        int shortSide = shortSide(size);
        int longSide = Math.max(size.getWidth(), size.getHeight());
        return shortSide >= cropSize
                && shortSide <= maximumShortSide
                && longSide <= maximumLongSide;
    }

    private static boolean isWithinAbsoluteLimit(@NonNull Size size) {
        return shortSide(size) <= MAXIMUM_SOURCE_SHORT_SIDE
                && Math.max(size.getWidth(), size.getHeight()) <= MAXIMUM_SOURCE_LONG_SIDE;
    }

    private static int shortSide(Size size) {
        return Math.min(size.getWidth(), size.getHeight());
    }

    private static long area(Size size) {
        return (long) size.getWidth() * size.getHeight();
    }

    private static boolean contains(@Nullable int[] values, int target) {
        if (values == null) return false;
        for (int value : values) if (value == target) return true;
        return false;
    }

    private static float clamp(float value, float min, float max) {
        return Math.max(min, Math.min(max, value));
    }

    private static final class FrameRatePlan {
        final RoundVideoSession.FrameRate frameRate;
        final Range<Integer> fpsRange;
        final OutputPair outputPair;

        FrameRatePlan(
                @NonNull RoundVideoSession.FrameRate frameRate,
                @Nullable Range<Integer> fpsRange,
                @NonNull OutputPair outputPair
        ) {
            this.frameRate = frameRate;
            this.fpsRange = fpsRange;
            this.outputPair = outputPair;
        }
    }

    private static final class CameraCandidate {
        final String id;
        final CameraCharacteristics characteristics;
        final Size[] sizes;
        final OutputPair regularPair;
        final FrameRatePlan frameRatePlan;

        CameraCandidate(
                @NonNull String id,
                @NonNull CameraCharacteristics characteristics,
                @NonNull Size[] sizes,
                @NonNull OutputPair regularPair,
                @NonNull FrameRatePlan frameRatePlan
        ) {
            this.id = id;
            this.characteristics = characteristics;
            this.sizes = sizes;
            this.regularPair = regularPair;
            this.frameRatePlan = frameRatePlan;
        }
    }

    private static final class OutputPair {
        final Size recording;
        final RoundVideoSession.CameraResolution cameraResolution;
        final int cropSize;

        OutputPair(
                Size recording,
                RoundVideoSession.CameraResolution cameraResolution,
                int cropSize
        ) {
            this.recording = recording;
            this.cameraResolution = cameraResolution;
            this.cropSize = cropSize;
        }
    }
}
