package app.exteraless.camera;

import android.content.Context;
import android.content.pm.PackageManager;
import android.graphics.Rect;
import android.graphics.SurfaceTexture;
import android.hardware.camera2.CameraCharacteristics;
import android.hardware.camera2.CameraManager;
import android.hardware.camera2.params.StreamConfigurationMap;
import android.hardware.display.DisplayManager;
import android.os.Build;
import android.os.Looper;
import android.util.Range;
import android.util.Size;
import android.view.Display;
import android.view.Surface;

import androidx.annotation.OptIn;
import androidx.camera.camera2.interop.Camera2CameraInfo;
import androidx.camera.camera2.interop.ExperimentalCamera2Interop;
import androidx.camera.core.Camera;
import androidx.camera.core.CameraControl;
import androidx.camera.core.CameraInfo;
import androidx.camera.core.CameraSelector;
import androidx.camera.core.CameraState;
import androidx.camera.core.ConcurrentCamera;
import androidx.camera.core.DisplayOrientedMeteringPointFactory;
import androidx.camera.core.FocusMeteringAction;
import androidx.camera.core.MirrorMode;
import androidx.camera.core.Preview;
import androidx.camera.core.SessionConfig;
import androidx.camera.core.SurfaceRequest;
import androidx.camera.core.UseCaseGroup;
import androidx.camera.core.ZoomState;
import androidx.camera.core.resolutionselector.AspectRatioStrategy;
import androidx.camera.core.resolutionselector.ResolutionSelector;
import androidx.camera.lifecycle.ProcessCameraProvider;
import androidx.core.content.ContextCompat;
import androidx.lifecycle.Lifecycle;
import androidx.lifecycle.LifecycleOwner;
import androidx.lifecycle.LifecycleRegistry;
import androidx.lifecycle.LiveData;
import androidx.lifecycle.Observer;

import com.google.common.util.concurrent.ListenableFuture;

import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.ApplicationLoader;
import org.telegram.messenger.FileLog;
import org.telegram.messenger.SharedConfig;
import org.telegram.ui.Stories.recorder.DualCameraView;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import app.exteraless.chats.ChatsConfig;

/**
 * Камера круглых видеосообщений на CameraX.
 *
 * Порт {@code com/exteragram/messenger/camera/CameraXSession.java} из exteraGram 12.9.0.
 * Третий движок рядом с Camera1 ({@link org.telegram.messenger.camera.CameraSession}) и
 * Camera2 ({@link org.telegram.messenger.camera.Camera2Session}); чем снимать, выбирает
 * {@link ChatsConfig#cameraType}.
 *
 * Что он умеет сверх Camera2:
 * <ul>
 *   <li>бесшовное переключение камер — обе линзы привязаны одновременно
 *       ({@link ConcurrentCamera}), и переключение не пересобирает сессию;</li>
 *   <li>старт на широкоугольной линзе ({@link ChatsConfig#startWithWideAngleCamera});</li>
 *   <li>отключение зеркала фронталки ({@link ChatsConfig#cameraMirrorMode});</li>
 *   <li>стабилизацию превью и 60 кадров, когда железо их тянет.</li>
 * </ul>
 *
 * Все методы, кроме явно помеченных, зовутся с UI-потока: CameraX привязывается к
 * жизненному циклу, а {@link LifecycleRegistry} требует главного потока.
 */
public class CameraXSession {

    /** Свой жизненный цикл: у нас нет Activity, к которой CameraX мог бы привязаться. */
    public static class CameraLifecycle implements LifecycleOwner {

        private final LifecycleRegistry lifecycleRegistry;

        public CameraLifecycle() {
            lifecycleRegistry = new LifecycleRegistry(this);
            lifecycleRegistry.setCurrentState(Lifecycle.State.CREATED);
        }

        @Override
        public Lifecycle getLifecycle() {
            return lifecycleRegistry;
        }

        public void start() {
            try {
                if (lifecycleRegistry.getCurrentState() != Lifecycle.State.DESTROYED) {
                    lifecycleRegistry.setCurrentState(Lifecycle.State.RESUMED);
                }
            } catch (Exception e) {
                FileLog.e(e);
            }
        }

        public void stop() {
            try {
                lifecycleRegistry.setCurrentState(Lifecycle.State.DESTROYED);
            } catch (Exception e) {
                FileLog.e(e);
            }
        }
    }

    /** Размер картинки, который CameraX выдал в поверхность: он же размер превью. */
    public interface PreviewSizeListener {
        void onPreviewSize(int width, int height);
    }

    private static final Range<Integer> FPS_60_RANGE = new Range<>(60, 60);
    private static final Range<Integer> FPS_30_RANGE = new Range<>(30, 30);
    /** Если характеристик сенсора нет, считаем его обычным 4:3. */
    private static final Size FALLBACK_SENSOR_ASPECT = new Size(4, 3);

    private static volatile Boolean seamlessSwitchingAvailableCache;

    private final CameraLifecycle lifecycle;
    private final Preview.SurfaceProvider surfaceProviderPrimary;
    private Preview.SurfaceProvider surfaceProviderSecondary;

    ProcessCameraProvider provider;
    Camera camera;
    Camera cameraFront;
    Camera cameraBack;
    private CameraControl cameraControl;
    private CameraControl cameraControlFront;
    private CameraControl cameraControlBack;
    private CameraSelector cameraSelector;
    private Preview previewUseCase;
    private Preview previewUseCaseBack;

    private boolean isFrontface;
    private boolean isInitiated;
    private boolean isDualMode;
    private boolean isBinding;
    private boolean isTorchOn;
    private boolean recorderControlsZoom;
    private boolean recorderUsePhysicalUltrawide;
    private RearUltrawide recorderUltrawide;
    private boolean recorderUltrawideActive;
    private Boolean recorderPrefer60Fps;
    private int recorderOutputSize;
    private java.util.function.Consumer<Exception> recorderErrorListener;
    private volatile int recordingFrameRate = 30;

    private record RearUltrawide(CameraSelector selector, String id, float ratio, float mainMaxZoom,
                                   boolean opticalSupported, boolean previewSupported) {}

    public CameraXSession(CameraLifecycle lifecycle, Preview.SurfaceProvider surfaceProvider) {
        this.lifecycle = lifecycle;
        this.surfaceProviderPrimary = surfaceProvider;
    }

    public void configureForRecorder(boolean prefer60Fps, boolean usePhysicalUltrawide, int outputSize,
                                     java.util.function.Consumer<Exception> onError) {
        recorderControlsZoom = true;
        recorderUsePhysicalUltrawide = usePhysicalUltrawide;
        recorderPrefer60Fps = prefer60Fps;
        recorderOutputSize = outputSize;
        recorderErrorListener = onError;
    }

    // ---- Создание и разбор ----

    public void initCamera(Context context, boolean frontface, boolean dual, Runnable onReady) {
        isFrontface = frontface;
        final ListenableFuture<ProcessCameraProvider> future;
        try {
            future = ProcessCameraProvider.getInstance(context);
        } catch (Throwable t) {
            FileLog.e(t);
            isInitiated = false;
            if (recorderErrorListener != null) recorderErrorListener.accept(new IllegalStateException("CameraX initialization failed", t));
            return;
        }
        future.addListener(() -> {
            try {
                provider = future.get();
                if (lifecycle.getLifecycle().getCurrentState() == Lifecycle.State.DESTROYED) {
                    return;
                }
                if (recorderControlsZoom && (!isFrontface || dual)) recorderUltrawide = findRearUltrawide(context);
                isDualMode = dual && !recorderUsePhysicalUltrawide && supportsConcurrentFrontBackPair();
                rebindCamera();
                if (!isReady() && recorderErrorListener != null) {
                    recorderErrorListener.accept(new IllegalStateException("CameraX could not bind a camera"));
                    return;
                }
                lifecycle.start();
                if (onReady != null) {
                    onReady.run();
                }
            } catch (Exception e) {
                FileLog.e(e);
                isInitiated = false;
                if (recorderErrorListener != null) recorderErrorListener.accept(e);
            }
        }, ContextCompat.getMainExecutor(context));
    }

    /** Закрытие может прилететь с потока камеры — уводим на UI, там живёт жизненный цикл. */
    public void closeCamera() {
        if (Looper.myLooper() != Looper.getMainLooper()) {
            AndroidUtilities.runOnUIThread(this::closeCamera);
            return;
        }
        try {
            unbindUseCases();
        } catch (Exception e) {
            FileLog.e(e);
        } finally {
            lifecycle.stop();
            isInitiated = false;
            clearCameraReferences();
        }
    }

    private void unbindUseCases() {
        // The recorder destroys its private lifecycle on close, releasing its entire SessionConfig.
        if (provider != null && !recorderControlsZoom) {
            provider.unbindAll();
        }
    }

    private void rebindCamera() {
        if (provider == null
                || lifecycle.getLifecycle().getCurrentState() == Lifecycle.State.DESTROYED
                || isBinding) {
            return;
        }
        isBinding = true;
        recordingFrameRate = 30;
        clearCameraReferences();
        try {
            unbindUseCases();
            if (isDualMode) {
                bindDualUseCases();
            } else {
                bindSingleUseCases();
            }
            isInitiated = camera != null;
        } catch (Exception e) {
            FileLog.e(e);
            isInitiated = false;
            try {
                unbindUseCases();
            } catch (Exception e2) {
                FileLog.e(e2);
            }
            clearCameraReferences();
        } finally {
            isBinding = false;
        }
    }

    private void clearCameraReferences() {
        cameraBack = null;
        cameraFront = null;
        camera = null;
        cameraControlBack = null;
        cameraControlFront = null;
        cameraControl = null;
        previewUseCaseBack = null;
        previewUseCase = null;
    }

    // ---- Привязка ----

    /**
     * Одна линза. Порядок попыток тот же, что у exteraGram: сперва запрошенные 60 кадров,
     * потом без стабилизации, потом 30, потом вообще без требований к частоте — на
     * каждом шаге превью пересобирается, потому что частота задаётся при сборке.
     */
    private void bindSingleUseCases() {
        CameraSelector standard = isFrontface ? CameraSelector.DEFAULT_FRONT_CAMERA : CameraSelector.DEFAULT_BACK_CAMERA;
        if (recorderControlsZoom && !isFrontface) {
            if (recorderUsePhysicalUltrawide && recorderUltrawide != null) {
                recorderUltrawideActive = true;
                bindSingleUseCases(recorderUltrawide.selector());
                if (camera != null) return;
                recorderUltrawideActive = false;
                recorderUltrawide = null;
            }
            CameraSelector withUltrawide = ultrawideRearSelector();
            if (withUltrawide != null) {
                bindSingleUseCases(withUltrawide);
                if (camera != null) return;
            }
        }
        bindSingleUseCases(standard);
    }

    @OptIn(markerClass = ExperimentalCamera2Interop.class)
    private RearUltrawide findRearUltrawide(Context context) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.P) return null;
        try {
            List<CameraInfo> rear = CameraSelector.DEFAULT_BACK_CAMERA.filter(provider.getAvailableCameraInfos());
            CameraInfo main = rear.get(0);
            Camera2CameraInfo mainInfo = Camera2CameraInfo.from(main);
            String mainId = mainInfo.getCameraId();
            CameraManager manager = context.getSystemService(CameraManager.class);
            if (manager == null) return null;
            CameraCharacteristics mainCharacteristics = manager.getCameraCharacteristics(mainId);
            // Prefer a logical camera that already reaches its wide lens without rebinding.
            if (CameraLensStops.supportsUltrawideZoom(mainCharacteristics)) return null;
            float mainFov = CameraLensStops.halfFieldOfViewTangent(mainCharacteristics);
            if (mainFov <= 0f) return null;
            Range<Float> mainRange = Build.VERSION.SDK_INT >= Build.VERSION_CODES.R
                    ? mainCharacteristics.get(CameraCharacteristics.CONTROL_ZOOM_RATIO_RANGE) : null;
            Float digitalZoom = mainCharacteristics.get(CameraCharacteristics.SCALER_AVAILABLE_MAX_DIGITAL_ZOOM);
            float mainMax = mainRange != null ? mainRange.getUpper() : digitalZoom == null ? 1f : digitalZoom;
            ArrayList<String> standalone = new ArrayList<>();
            for (CameraInfo info : rear) standalone.add(Camera2CameraInfo.from(info).getCameraId());
            Set<String> physical = mainCharacteristics.getPhysicalCameraIds();
            Set<String> candidates = new HashSet<>(standalone);
            candidates.addAll(physical);
            RearUltrawide best = null;
            for (String id : candidates) {
                if (id.equals(mainId)) continue;
                try {
                    CameraCharacteristics characteristics = manager.getCameraCharacteristics(id);
                    float fov = CameraLensStops.halfFieldOfViewTangent(characteristics);
                    float ratio = fov > 0f ? mainFov / fov : 1f;
                    if (ratio < 0.4f || ratio >= 0.8f || best != null && ratio >= best.ratio()
                            || CameraLensStops.supportsUltrawideZoom(characteristics) && standalone.contains(id) && !physical.contains(id)) continue;
                    CameraSelector.Builder selector = new CameraSelector.Builder()
                            .requireLensFacing(CameraSelector.LENS_FACING_BACK);
                    String logicalId = standalone.contains(id) ? id : mainId;
                    selector.addCameraFilter(infos -> {
                        ArrayList<CameraInfo> matching = new ArrayList<>(1);
                        for (CameraInfo info : infos) {
                            if (logicalId.equals(Camera2CameraInfo.from(info).getCameraId())) matching.add(info);
                        }
                        return matching;
                    });
                    if (!standalone.contains(id)) selector.setPhysicalCameraId(id);
                    best = new RearUltrawide(selector.build(), id, Math.round(ratio * 10f) / 10f, mainMax,
                            hasMode(characteristics.get(CameraCharacteristics.LENS_INFO_AVAILABLE_OPTICAL_STABILIZATION),
                                    android.hardware.camera2.CaptureRequest.LENS_OPTICAL_STABILIZATION_MODE_ON),
                            Build.VERSION.SDK_INT >= 33 && hasMode(characteristics.get(
                                    CameraCharacteristics.CONTROL_AVAILABLE_VIDEO_STABILIZATION_MODES),
                                    android.hardware.camera2.CaptureRequest.CONTROL_VIDEO_STABILIZATION_MODE_PREVIEW_STABILIZATION));
                } catch (Exception e) {
                    FileLog.e("CameraX cannot inspect rear module " + id, e);
                }
            }
            return best;
        } catch (Exception e) {
            FileLog.e("CameraX could not discover a separate ultrawide camera", e);
            return null;
        }
    }

    public float getRecorderUltrawideRatio(boolean front) {
        return front || recorderUltrawide == null ? 1f : recorderUltrawide.ratio();
    }

    public float getRecorderMainMaxZoom() {
        return recorderUltrawide == null ? 1f : recorderUltrawide.mainMaxZoom();
    }

    public boolean isRecorderUltrawideActive() {
        return recorderUltrawideActive;
    }

    @OptIn(markerClass = ExperimentalCamera2Interop.class)
    private CameraSelector ultrawideRearSelector() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) return null;
        try {
            List<CameraInfo> rearCameras = CameraSelector.DEFAULT_BACK_CAMERA.filter(provider.getAvailableCameraInfos());
            CameraInfo widest = null;
            float minimumRatio = 1f;
            for (CameraInfo info : rearCameras) {
                Range<Float> range = Camera2CameraInfo.from(info)
                        .getCameraCharacteristic(CameraCharacteristics.CONTROL_ZOOM_RATIO_RANGE);
                if (CameraLensStops.supportsUltrawideZoom(range) && range.getLower() < minimumRatio) {
                    widest = info;
                    minimumRatio = range.getLower();
                }
            }
            if (widest == null || widest.equals(rearCameras.get(0))) return null;
            String id = Camera2CameraInfo.from(widest).getCameraId();
            return new CameraSelector.Builder().requireLensFacing(CameraSelector.LENS_FACING_BACK)
                    .addCameraFilter(cameras -> {
                        ArrayList<CameraInfo> matching = new ArrayList<>(1);
                        for (CameraInfo info : cameras) {
                            if (id.equals(Camera2CameraInfo.from(info).getCameraId())) matching.add(info);
                        }
                        return matching;
                    }).build();
        } catch (Exception e) {
            FileLog.e(e);
            return null;
        }
    }

    private void bindSingleUseCases(CameraSelector selector) {
        try {
            cameraSelector = selector;
            if (!provider.hasCamera(cameraSelector)) {
                isInitiated = false;
                return;
            }
            final boolean extendedFps = recorderPrefer60Fps != null
                    ? recorderPrefer60Fps : ChatsConfig.extendedFramesPerSecond.Bool();
            final RoundStabilization stabilization = stabilizationFor(cameraSelector);

            previewUseCase = buildPreview(cameraSelector, stabilization, null, extendedFps);
            previewUseCase.setSurfaceProvider(surfaceProviderPrimary);

            if (extendedFps) {
                camera = tryBindSingleAtExtendedFrameRate();
                if (camera == null && stabilization != RoundStabilization.NONE) {
                    previewUseCase = buildPreview(cameraSelector, RoundStabilization.NONE, null, true);
                    previewUseCase.setSurfaceProvider(surfaceProviderPrimary);
                    camera = tryBindSingleAtExtendedFrameRate();
                }
                if (camera == null) {
                    previewUseCase = buildPreview(cameraSelector, stabilization, null, false);
                    previewUseCase.setSurfaceProvider(surfaceProviderPrimary);
                    camera = tryBindSingleAtFrameRate(FPS_30_RANGE);
                }
            } else {
                camera = tryBindSingleAtFrameRate(FPS_30_RANGE);
            }

            if (camera == null) {
                try {
                    camera = provider.bindToLifecycle(lifecycle, cameraSelector, previewUseCase);
                } catch (Exception e) {
                    FileLog.e(e);
                }
            }
            if (camera == null && stabilization != RoundStabilization.NONE) {
                previewUseCase = buildPreview(cameraSelector, RoundStabilization.NONE, null, false);
                previewUseCase.setSurfaceProvider(surfaceProviderPrimary);
                camera = tryBindSingleAtFrameRate(FPS_30_RANGE);
                if (camera == null) {
                    camera = provider.bindToLifecycle(lifecycle, cameraSelector, previewUseCase);
                }
            }
            if (camera == null) {
                isInitiated = false;
                return;
            }
            cameraControl = camera.getCameraControl();
            observeCameraState(camera);
            if (!recorderControlsZoom) applyInitialZoom(camera, cameraControl);
            updateTorchState();
        } catch (Exception e) {
            FileLog.e(e);
            app.exteraless.crash.CrashLog.reportFailure("camera_bind", e);
            isInitiated = false;
        }
    }

    /**
     * Обе линзы сразу — ради переключения без паузы. Частота при двух камерах даётся
     * тяжелее. При запросе 60 FPS сначала пробуем одну камеру, если пара не справляется.
     */
    private void bindDualUseCases() {
        final boolean extendedFps = recorderPrefer60Fps != null
                ? recorderPrefer60Fps : ChatsConfig.extendedFramesPerSecond.Bool();
        Range<Integer> range = extendedFps ? FPS_60_RANGE : FPS_30_RANGE;
        RoundStabilization front = stabilizationFor(CameraSelector.DEFAULT_FRONT_CAMERA);
        RoundStabilization back = stabilizationFor(CameraSelector.DEFAULT_BACK_CAMERA);
        ConcurrentCamera concurrent = tryBindConcurrentCameras(range, front, back);
        if (concurrent == null && extendedFps) {
            isDualMode = false;
            bindSingleUseCases();
            return;
        }
        if (concurrent == null && range != null) {
            range = null;
            concurrent = tryBindConcurrentCameras(null, front, back);
        }
        if (concurrent == null) {
            isDualMode = false;
            bindSingleUseCases();
            return;
        }
        if (range != null) {
            recordingFrameRate = range.getLower();
        }
        for (Camera bound : concurrent.getCameras()) {
            if (bound.getCameraInfo().getLensFacing() == CameraSelector.LENS_FACING_FRONT) {
                cameraFront = bound;
                cameraControlFront = bound.getCameraControl();
                if (!recorderControlsZoom) applyInitialZoom(cameraFront, cameraControlFront);
            } else {
                cameraBack = bound;
                cameraControlBack = bound.getCameraControl();
                if (!recorderControlsZoom) applyInitialZoom(cameraBack, cameraControlBack);
            }
            observeCameraState(bound);
        }
        updateActiveControl(isFrontface);
        updateTorchState();
    }

    private ConcurrentCamera tryBindConcurrentCameras(Range<Integer> range,
                                                       RoundStabilization front, RoundStabilization back) {
        ConcurrentCamera result = bindPair(range, front, back);
        if (result == null && (front != RoundStabilization.NONE || back != RoundStabilization.NONE)) {
            result = bindPair(range, RoundStabilization.NONE, RoundStabilization.NONE);
        }
        return result;
    }

    private ConcurrentCamera bindPair(Range<Integer> range, RoundStabilization frontMode, RoundStabilization backMode) {
        try {
            final boolean sixty = FPS_60_RANGE.equals(range);

            previewUseCase = buildPreview(CameraSelector.DEFAULT_FRONT_CAMERA, frontMode, range, sixty);
            previewUseCase.setSurfaceProvider(surfaceProviderPrimary);

            previewUseCaseBack = buildPreview(CameraSelector.DEFAULT_BACK_CAMERA, backMode, range, sixty);
            if (surfaceProviderSecondary != null) {
                previewUseCaseBack.setSurfaceProvider(surfaceProviderSecondary);
            }

            List<ConcurrentCamera.SingleCameraConfig> configs = new ArrayList<>(2);
            configs.add(new ConcurrentCamera.SingleCameraConfig(CameraSelector.DEFAULT_FRONT_CAMERA,
                    new UseCaseGroup.Builder().addUseCase(previewUseCase).build(), lifecycle));
            configs.add(new ConcurrentCamera.SingleCameraConfig(CameraSelector.DEFAULT_BACK_CAMERA,
                    new UseCaseGroup.Builder().addUseCase(previewUseCaseBack).build(), lifecycle));
            ConcurrentCamera pair = provider.bindToLifecycle(configs);
            FileLog.d("CameraX dual stabilization requested: front=" + frontMode + " back=" + backMode);
            return pair;
        } catch (Exception e) {
            FileLog.e(e);
            try {
                provider.unbindAll();
            } catch (Exception e2) {
                FileLog.e(e2);
            }
            return null;
        }
    }

    private Camera tryBindSingleAtExtendedFrameRate() {
        try {
            SessionConfig.Builder builder = new SessionConfig.Builder(previewUseCase);
            Range<Integer> range = selectExtendedFpsRange(
                    provider.getCameraInfo(cameraSelector).getSupportedFrameRateRanges(builder.build()));
            if (range == null) {
                return null;
            }
            builder.setFrameRateRange(range);
            return tryBindSingleSession(builder.build(), range.getUpper());
        } catch (Exception e) {
            FileLog.e(e);
            return null;
        }
    }

    private Camera tryBindSingleAtFrameRate(Range<Integer> range) {
        try {
            CameraInfo info = provider.getCameraInfo(cameraSelector);
            SessionConfig.Builder builder = new SessionConfig.Builder(previewUseCase);
            if (!info.getSupportedFrameRateRanges(builder.build()).contains(range)) {
                return null;
            }
            builder.setFrameRateRange(range);
            return tryBindSingleSession(builder.build(), range.getUpper());
        } catch (Exception e) {
            FileLog.e(e);
            return null;
        }
    }

    private Camera tryBindSingleSession(SessionConfig sessionConfig, int frameRate) {
        try {
            if (!provider.getCameraInfo(cameraSelector).isSessionConfigSupported(sessionConfig)) {
                return null;
            }
            Camera bound = provider.bindToLifecycle(lifecycle, cameraSelector, sessionConfig);
            if (bound != null) {
                recordingFrameRate = frameRate;
            }
            return bound;
        } catch (Exception e) {
            FileLog.e(e);
            return null;
        }
    }

    private static boolean hasMode(int[] modes, int expected) {
        if (modes != null) for (int mode : modes) if (mode == expected) return true;
        return false;
    }

    @OptIn(markerClass = ExperimentalCamera2Interop.class)
    private RoundStabilization stabilizationFor(CameraSelector selector) {
        if (!ChatsConfig.cameraStabilization.Bool()) return RoundStabilization.NONE;
        boolean opticalOnly = app.heartgram.HeartGramPrefs.prefs().getBoolean("camera_ois_only", false);
        // CameraX may return the logical camera's capabilities even when targeting a physical lens.
        RearUltrawide module = recorderUltrawide != null && selector == recorderUltrawide.selector()
                ? recorderUltrawide : null;
        boolean preview = !opticalOnly && (module == null || module.previewSupported())
                && isPreviewStabilizationSupported(selector);
        boolean optical = false;
        if (!preview && (module == null || module.opticalSupported())) {
            try {
                optical = hasMode(Camera2CameraInfo.from(provider.getCameraInfo(selector))
                                .getCameraCharacteristic(CameraCharacteristics.LENS_INFO_AVAILABLE_OPTICAL_STABILIZATION),
                        android.hardware.camera2.CaptureRequest.LENS_OPTICAL_STABILIZATION_MODE_ON);
            } catch (Exception e) {
                FileLog.e(e);
            }
        }
        return RoundStabilization.select(true, opticalOnly, preview, optical);
    }

    @OptIn(markerClass = ExperimentalCamera2Interop.class)
    private Preview buildPreview(CameraSelector selector, RoundStabilization stabilization,
                                 Range<Integer> range, boolean prefer60) {
        final Size sensorAspect = getSensorAspect(selector);
        final Set<Size> capable60 = prefer60 ? get60FpsCapableSizes(selector) : Collections.emptySet();
        // Both recorder inputs stay live for instant flips, even with PiP hidden.
        final boolean compact = prefer60 || (recorderControlsZoom && isDualMode);

        Preview.Builder builder = new Preview.Builder()
                .setResolutionSelector(new ResolutionSelector.Builder()
                        .setAspectRatioStrategy(AspectRatioStrategy.RATIO_4_3_FALLBACK_AUTO_STRATEGY)
                        .setResolutionFilter((sizes, rotation) ->
                                sortRoundPreviewSizes(sizes, sensorAspect, capable60, recorderOutputSize, compact))
                        .setAllowedResolutionMode(ResolutionSelector.PREFER_CAPTURE_RATE_OVER_HIGHER_RESOLUTION)
                        .build());
        if (range != null) {
            builder.setTargetFrameRate(range);
        }
        builder.setPreviewStabilizationEnabled(stabilization == RoundStabilization.VIDEO);
        androidx.camera.camera2.interop.Camera2Interop.Extender<Preview> interop =
                new androidx.camera.camera2.interop.Camera2Interop.Extender<>(builder);
        interop.setSessionCaptureCallback(CameraDiagnostics.stabilizationProbe("CameraX"));
        if (stabilization == RoundStabilization.OPTICAL) {
            interop.setCaptureRequestOption(android.hardware.camera2.CaptureRequest.CONTROL_VIDEO_STABILIZATION_MODE,
                            android.hardware.camera2.CaptureRequest.CONTROL_VIDEO_STABILIZATION_MODE_OFF)
                    .setCaptureRequestOption(android.hardware.camera2.CaptureRequest.LENS_OPTICAL_STABILIZATION_MODE,
                            android.hardware.camera2.CaptureRequest.LENS_OPTICAL_STABILIZATION_MODE_ON);
        }
        if (!ChatsConfig.cameraMirrorMode.Bool()) {
            builder.setMirrorMode(MirrorMode.MIRROR_MODE_OFF);
        }
        return builder.build();
    }

    // ---- Выбор разрешения ----

    /**
     * Порядок предпочтений для круглого видео.
     * Сначала то, что не меньше кружка; из них — умеющее 60 кадров; дальше меньше
     * обрезки по краям, и лишь потом просто ближе к нужной стороне.
     */
    private static List<Size> sortRoundPreviewSizes(List<Size> sizes, Size sensorAspect, Set<Size> capable60, int outputSize, boolean compact) {
        List<Size> sorted = new ArrayList<>(sizes);
        final int target = outputSize > 0 ? outputSize : com.exteragram.messenger.utils.system.SystemUtils
                .getRoundVideoResolution();
        final int comfortable = compact || target == 576 ? 720 : Math.min(1080, target * 2);
        final int sensorShort = Math.min(sensorAspect.getWidth(), sensorAspect.getHeight());
        final int sensorLong = Math.max(sensorAspect.getWidth(), sensorAspect.getHeight());
        sorted.sort((a, b) -> compareRoundPreviewSizes(a, b, target, comfortable, sensorShort, sensorLong, capable60));
        return sorted;
    }

    private static int compareRoundPreviewSizes(Size a, Size b, int target, int comfortable,
                                                int sensorShort, int sensorLong, Set<Size> capable60) {
        final int aShort = Math.min(a.getWidth(), a.getHeight());
        final int aLong = Math.max(a.getWidth(), a.getHeight());
        final int bShort = Math.min(b.getWidth(), b.getHeight());
        final int bLong = Math.max(b.getWidth(), b.getHeight());

        final boolean aEnough = aShort >= target;
        if (aEnough != (bShort >= target)) {
            return aEnough ? -1 : 1;
        }
        if (!aEnough) {
            int cmp = Integer.compare(bShort, aShort);
            if (cmp != 0) {
                return cmp;
            }
        }
        // A 4K feed can have a better aspect ratio but stalls the square encoder.
        final boolean aBounded = aShort <= 1088 && aLong <= 1920;
        final boolean bBounded = bShort <= 1088 && bLong <= 1920;
        if (aBounded != bBounded) return aBounded ? -1 : 1;
        final boolean aFast = capable60.contains(a);
        if (aFast != capable60.contains(b)) return aFast ? -1 : 1;
        // Prefer 720 lines. If unavailable, avoid a full HD stream when the
        // same camera can supply an intermediate size at the requested rate.
        if (comfortable == 720) {
            boolean aCompact = aShort >= 720 && aLong <= 1280 && aShort <= 768;
            boolean bCompact = bShort >= 720 && bLong <= 1280 && bShort <= 768;
            if (aCompact != bCompact) return aCompact ? -1 : 1;
            boolean aMedium = aShort >= 720 && aLong <= 1280 && aShort <= 960;
            boolean bMedium = bShort >= 720 && bLong <= 1280 && bShort <= 960;
            if (aMedium != bMedium) return aMedium ? -1 : 1;
        }
        int cmp = Long.compare(
                calculateFieldOfViewPenalty(aShort, aLong, sensorShort, sensorLong) * bShort,
                calculateFieldOfViewPenalty(bShort, bLong, sensorShort, sensorLong) * aShort);
        if (cmp != 0) return cmp;
        final boolean aComfortable = aShort >= comfortable;
        if (aComfortable != (bShort >= comfortable)) {
            return aComfortable ? -1 : 1;
        }
        if (!aComfortable) {
            cmp = Integer.compare(bShort, aShort);
            if (cmp != 0) {
                return cmp;
            }
        }
        cmp = Integer.compare(Math.abs(aShort - comfortable), Math.abs(bShort - comfortable));
        if (cmp != 0) {
            return cmp;
        }
        return Long.compare((long) a.getWidth() * a.getHeight(), (long) b.getWidth() * b.getHeight());
    }

    /** Насколько кадр уже сенсора: чем шире — тем меньше штраф. */
    private static long calculateFieldOfViewPenalty(int shortSide, int longSide, int sensorShort, int sensorLong) {
        long frame = (long) shortSide * sensorLong;
        return Math.max(0L, (((long) longSide * sensorShort) - frame) * 100 - frame);
    }

    @OptIn(markerClass = ExperimentalCamera2Interop.class)
    private Set<Size> get60FpsCapableSizes(CameraSelector selector) {
        Set<Size> result = new HashSet<>();
        try {
            if (provider == null || selector == null || !provider.hasCamera(selector)) {
                return result;
            }
            StreamConfigurationMap map = Camera2CameraInfo.from(provider.getCameraInfo(selector))
                    .getCameraCharacteristic(CameraCharacteristics.SCALER_STREAM_CONFIGURATION_MAP);
            Size[] sizes = map != null ? map.getOutputSizes(SurfaceTexture.class) : null;
            if (sizes != null) {
                for (Size size : sizes) {
                    long minDuration = map.getOutputMinFrameDuration(SurfaceTexture.class, size);
                    // 16 666 667 нс на кадр — это ровно 60 кадров в секунду.
                    if (minDuration > 0 && minDuration <= 16666667L) {
                        result.add(size);
                    }
                }
            }
        } catch (Exception e) {
            FileLog.e(e);
        }
        return result;
    }

    @OptIn(markerClass = ExperimentalCamera2Interop.class)
    private Size getSensorAspect(CameraSelector selector) {
        try {
            if (provider != null && selector != null && provider.hasCamera(selector)) {
                Rect array = Camera2CameraInfo.from(provider.getCameraInfo(selector))
                        .getCameraCharacteristic(CameraCharacteristics.SENSOR_INFO_ACTIVE_ARRAY_SIZE);
                if (array != null && array.width() > 0 && array.height() > 0) {
                    return new Size(array.width(), array.height());
                }
            }
        } catch (Exception e) {
            FileLog.e(e);
        }
        return FALLBACK_SENSOR_ASPECT;
    }

    private static Range<Integer> selectExtendedFpsRange(Collection<Range<Integer>> ranges) {
        if (ranges == null) {
            return null;
        }
        Range<Integer> best = null;
        for (Range<Integer> range : ranges) {
            if (range == null || !range.getUpper().equals(FPS_60_RANGE.getUpper())) {
                continue;
            }
            if (FPS_60_RANGE.equals(range)) {
                return range;  // строго 60 — лучше плавающего диапазона
            }
            if (best == null || range.getLower() > best.getLower()) {
                best = range;
            }
        }
        return best;
    }

    private boolean isPreviewStabilizationSupported(CameraSelector selector) {
        if (selector == null) {
            return false;
        }
        try {
            if (provider == null || !provider.hasCamera(selector)) {
                return false;
            }
            // Selectors with custom filters are created per session; a static cache leaks them.
            return Preview.getPreviewCapabilities(provider.getCameraInfo(selector))
                    .isStabilizationSupported();
        } catch (Exception e) {
            FileLog.e(e);
            return false;
        }
    }

    // ---- Две камеры сразу ----

    /** Доступно ли бесшовное переключение: нужна и поддержка кружка, и пара линз. */
    public static boolean isRoundDualAvailable(Context context) {
        return DualCameraView.roundDualAvailableStatic(context) && isSeamlessSwitchingAvailable(context);
    }

    public static boolean isSeamlessSwitchingAvailable(Context context) {
        if (seamlessSwitchingAvailableCache != null) {
            return seamlessSwitchingAvailableCache;
        }
        seamlessSwitchingAvailableCache = SharedConfig.getDevicePerformanceClass() >= SharedConfig.PERFORMANCE_CLASS_AVERAGE
                && SharedConfig.allowPreparingHevcPlayers()
                && hasConcurrentFrontBackPair(context);
        return seamlessSwitchingAvailableCache;
    }

    /**
     * Система обещает пару «фронтальная + основная» одновременно. Спрашиваем camera2
     * напрямую: {@link ProcessCameraProvider} на этот вопрос отвечает только после
     * инициализации, а знать надо раньше — до создания сессии.
     */
    private static boolean hasConcurrentFrontBackPair(Context context) {
        if (context == null || Build.VERSION.SDK_INT < Build.VERSION_CODES.R) {
            return false;
        }
        PackageManager packageManager = context.getPackageManager();
        if (packageManager == null
                || !packageManager.hasSystemFeature(PackageManager.FEATURE_CAMERA_CONCURRENT)) {
            return false;
        }
        CameraManager cameraManager = context.getSystemService(CameraManager.class);
        if (cameraManager == null) {
            return false;
        }
        try {
            for (Set<String> ids : cameraManager.getConcurrentCameraIds()) {
                boolean front = false;
                boolean back = false;
                for (String id : ids) {
                    Integer facing = cameraManager.getCameraCharacteristics(id)
                            .get(CameraCharacteristics.LENS_FACING);
                    if (facing == null) {
                        continue;
                    }
                    if (facing == CameraCharacteristics.LENS_FACING_FRONT) {
                        front = true;
                    } else if (facing == CameraCharacteristics.LENS_FACING_BACK) {
                        back = true;
                    }
                }
                if (front && back) {
                    return true;
                }
            }
        } catch (Exception e) {
            FileLog.e(e);
        }
        return false;
    }

    private boolean supportsConcurrentFrontBackPair() {
        if (provider == null) {
            return false;
        }
        for (List<CameraInfo> combination : provider.getAvailableConcurrentCameraInfos()) {
            boolean front = false;
            boolean back = false;
            for (CameraInfo info : combination) {
                if (info.getLensFacing() == CameraSelector.LENS_FACING_FRONT) {
                    front = true;
                } else if (info.getLensFacing() == CameraSelector.LENS_FACING_BACK) {
                    back = true;
                }
            }
            if (front && back) {
                return true;
            }
        }
        return false;
    }

    // ---- Зум, фокус, вспышка ----

    /**
     * Стартовый зум. Широкоугольная линза — это зум меньше единицы, и он приезжает не
     * сразу: пока камера не открылась, {@link ZoomState} пуст, поэтому ждём его через
     * наблюдателя и ставим минимум один раз.
     */
    private void applyInitialZoom(final Camera camera, final CameraControl control) {
        if (control == null || camera == null) {
            return;
        }
        control.setZoomRatio(1.0f);
        if (!wantsWideAngleStart(camera)) {
            return;
        }
        final LiveData<ZoomState> zoomState = camera.getCameraInfo().getZoomState();
        if (zoomState.getValue() != null) {
            applyWideAngle(control, zoomState.getValue());
            return;
        }
        zoomState.observe(lifecycle, new Observer<ZoomState>() {
            @Override
            public void onChanged(ZoomState state) {
                if (state == null) {
                    return;
                }
                zoomState.removeObserver(this);
                if (wantsWideAngleStart(camera)) {
                    applyWideAngle(control, state);
                }
            }
        });
    }

    private void applyWideAngle(CameraControl control, ZoomState state) {
        if (state == null || state.getMinZoomRatio() >= 1.0f) {
            return;
        }
        control.setZoomRatio(state.getMinZoomRatio());
    }

    /**
     * Основная камера — по настройке. Фронталка — всегда: у неё зум меньше единицы
     * означает не другую линзу, а полный сенсор вместо кропа (Pixel: 0.9× — это
     * 3840×2736 против 3440×2448 на «1×»), и это её штатный угол.
     */
    private boolean wantsWideAngleStart(Camera camera) {
        if (camera == null) {
            return false;
        }
        return camera.getCameraInfo().getLensFacing() == CameraSelector.LENS_FACING_FRONT
                || ChatsConfig.startWithWideAngleCamera.Bool();
    }

    public void focusToPoint(float x, float y, float viewWidth, float viewHeight) {
        Display display;
        if (cameraControl == null || camera == null || viewWidth <= 0 || viewHeight <= 0
                || (display = getDefaultDisplay()) == null) {
            return;
        }
        try {
            cameraControl.startFocusAndMetering(new FocusMeteringAction.Builder(
                    new DisplayOrientedMeteringPointFactory(display, camera.getCameraInfo(), viewWidth, viewHeight)
                            .createPoint(x, y),
                    FocusMeteringAction.FLAG_AF | FocusMeteringAction.FLAG_AE).build());
        } catch (Exception e) {
            FileLog.e(e);
        }
    }

    public void setTorchEnabled(boolean enabled) {
        isTorchOn = enabled;
        updateTorchState();
    }

    /** Подсветка есть только у основной камеры, поэтому фронтальную всегда гасим. */
    private void updateTorchState() {
        try {
            if (!isDualMode) {
                if (camera == null || cameraControl == null || !camera.getCameraInfo().hasFlashUnit()) {
                    return;
                }
                boolean back = camera.getCameraInfo().getLensFacing() == CameraSelector.LENS_FACING_BACK;
                cameraControl.enableTorch(isTorchOn && back);
                return;
            }
            if (cameraControlFront != null) {
                cameraControlFront.enableTorch(false);
            }
            if (cameraControlBack == null || cameraBack == null
                    || !cameraBack.getCameraInfo().hasFlashUnit()) {
                return;
            }
            cameraControlBack.enableTorch(isTorchOn && !isFrontface);
        } catch (Exception e) {
            FileLog.e(e);
        }
    }

    public boolean setRecorderExposure(int index) {
        if (camera == null || cameraControl == null) return false;
        try {
            var state = camera.getCameraInfo().getExposureState();
            if (!state.isExposureCompensationSupported() || !state.getExposureCompensationRange().contains(index)) return false;
            cameraControl.setExposureCompensationIndex(index);
            return true;
        } catch (IllegalStateException | IllegalArgumentException unavailable) {
            return false;
        }
    }

    public void setZoomRatio(float ratio) {
        if (cameraControl == null) {
            return;
        }
        cameraControl.setZoomRatio(ratio);
    }

    public float getZoomRatio() {
        ZoomState state = zoomState();
        return state == null ? 1f : state.getZoomRatio();
    }

    public float getMinZoomRatio() {
        ZoomState state = zoomState();
        return state == null ? 1f : state.getMinZoomRatio();
    }

    public float getMaxZoomRatio() {
        ZoomState state = zoomState();
        return state == null ? 1f : state.getMaxZoomRatio();
    }

    public float getLinearZoom() {
        ZoomState state = zoomState();
        return state == null ? 0f : state.getLinearZoom();
    }

    private ZoomState zoomState() {
        return camera == null ? null : camera.getCameraInfo().getZoomState().getValue();
    }

    public ZoomState getZoomState(boolean front) {
        Camera selected = isDualMode ? (front ? cameraFront : cameraBack) : camera;
        return selected == null ? null : selected.getCameraInfo().getZoomState().getValue();
    }

    // ---- Переключение камер ----

    public void switchCamera() {
        isFrontface = !isFrontface;
        if (isDualMode && cameraFront != null && cameraBack != null) {
            // Обе линзы уже привязаны — меняется только та, с которой снимаем.
            updateActiveControl(isFrontface);
            updateTorchState();
        } else {
            rebindCamera();
        }
    }

    private void updateActiveControl(boolean frontface) {
        camera = frontface ? cameraFront : cameraBack;
        cameraControl = frontface ? cameraControlFront : cameraControlBack;
    }

    public void setSecondSurfaceProvider(Preview.SurfaceProvider surfaceProvider) {
        surfaceProviderSecondary = surfaceProvider;
        if (isInitiated && isDualMode && previewUseCaseBack != null) {
            previewUseCaseBack.setSurfaceProvider(surfaceProvider);
        }
    }

    // ---- Состояние ----

    public boolean isInitiated() {
        return isInitiated;
    }

    public boolean isReady() {
        return isInitiated && !isBinding && camera != null;
    }

    public boolean isDualMode() {
        return isDualMode;
    }

    public boolean isFrontface() {
        return isFrontface;
    }

    @OptIn(markerClass = ExperimentalCamera2Interop.class)
    public String getActiveCameraId() {
        return getCameraId(isFrontface);
    }

    @OptIn(markerClass = ExperimentalCamera2Interop.class)
    public String getCameraId(boolean front) {
        if (!front && recorderUltrawideActive && recorderUltrawide != null) return recorderUltrawide.id();
        Camera selected = isDualMode ? (front ? cameraFront : cameraBack) : camera;
        if (selected == null) {
            return null;
        }
        try {
            return Camera2CameraInfo.from(selected.getCameraInfo()).getCameraId();
        } catch (Exception e) {
            FileLog.e(e);
            return null;
        }
    }

    public boolean isActiveCameraFrontface() {
        if (camera == null) {
            return isFrontface;
        }
        switch (camera.getCameraInfo().getLensFacing()) {
            case CameraSelector.LENS_FACING_FRONT:
                return true;
            case CameraSelector.LENS_FACING_BACK:
                return false;
            default:
                return isFrontface;
        }
    }

    public int getRecordingFrameRate() {
        return recordingFrameRate;
    }

    public int getDisplayOrientation() {
        Display display = getDefaultDisplay();
        int rotation = display != null ? display.getRotation() : Surface.ROTATION_0;
        switch (rotation) {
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

    public static final class CameraStateFailure extends IllegalStateException {
        public final int facing;

        private CameraStateFailure(Camera camera, CameraState.StateError error) {
            super("CameraX error " + error.getCode(), error.getCause());
            facing = camera.getCameraInfo().getLensFacing();
        }
    }

    private void observeCameraState(Camera camera) {
        try {
            camera.getCameraInfo().getCameraState().observe(lifecycle, state -> {
                CameraState.StateError error = state.getError();
                if (error == null) {
                    return;
                }
                FileLog.e("CameraX camera state error: code=" + error.getCode() + " type=" + state.getType());
                if (error.getCause() != null) {
                    FileLog.e(error.getCause());
                }
                if (error.getType() == CameraState.ErrorType.CRITICAL) {
                    CameraStateFailure failure = new CameraStateFailure(camera, error);
                    app.exteraless.crash.CrashLog.reportFailure("camera_state_" + error.getCode(), failure);
                    if (recorderErrorListener != null) recorderErrorListener.accept(failure);
                }
            });
        } catch (Exception e) {
            FileLog.e(e);
        }
    }

    private static Display getDefaultDisplay() {
        DisplayManager manager = (DisplayManager) ApplicationLoader.applicationContext
                .getSystemService(Context.DISPLAY_SERVICE);
        return manager != null ? manager.getDisplay(Display.DEFAULT_DISPLAY) : null;
    }

    // ---- Поверхность ----

    /**
     * Мост между CameraX и текстурой GL-потока: CameraX сам просит поверхность, мы
     * отдаём ему {@link SurfaceTexture} кружка и сообщаем наверх итоговый размер —
     * сперва запрошенный, потом уточнённый по кадрированию.
     */
    public static Preview.SurfaceProvider createSurfaceProvider(final Context context,
                                                                final SurfaceTexture surfaceTexture,
                                                                final PreviewSizeListener listener) {
        return request -> {
            try {
                final Size resolution = request.getResolution();
                listener.onPreviewSize(resolution.getWidth(), resolution.getHeight());
                request.setTransformationInfoListener(ContextCompat.getMainExecutor(context), info -> {
                    Rect crop = info.getCropRect();
                    listener.onPreviewSize(
                            crop.width() > 0 ? crop.width() : resolution.getWidth(),
                            crop.height() > 0 ? crop.height() : resolution.getHeight());
                });
                surfaceTexture.setDefaultBufferSize(resolution.getWidth(), resolution.getHeight());
                final Surface surface = new Surface(surfaceTexture);
                request.provideSurface(surface, ContextCompat.getMainExecutor(context), result -> {
                    request.clearTransformationInfoListener();
                    surface.release();
                });
            } catch (Exception e) {
                FileLog.e(e);
                request.willNotProvideSurface();
            }
        };
    }
}
