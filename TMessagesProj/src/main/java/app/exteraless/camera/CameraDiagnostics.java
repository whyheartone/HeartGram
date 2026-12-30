package app.exteraless.camera;

import android.Manifest;
import android.content.Context;
import android.content.pm.PackageManager;
import android.graphics.Rect;
import android.hardware.camera2.CameraAccessException;
import android.hardware.camera2.CameraCharacteristics;
import android.hardware.camera2.CameraManager;
import android.os.Build;
import android.text.TextUtils;
import android.util.Range;

import org.telegram.messenger.FileLog;
import org.telegram.messenger.MessagesController;
import org.telegram.messenger.R;
import org.telegram.messenger.UserConfig;

import app.exteraless.chats.ChatsConfig;

import java.text.NumberFormat;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.telegram.messenger.LocaleController.formatString;
import static org.telegram.messenger.LocaleController.getString;

public final class CameraDiagnostics {

    private CameraDiagnostics() {}

    private static final java.util.concurrent.ConcurrentHashMap<String, String> stabilization =
            new java.util.concurrent.ConcurrentHashMap<>();

    public static android.hardware.camera2.CameraCaptureSession.CaptureCallback stabilizationProbe(String api) {
        return new android.hardware.camera2.CameraCaptureSession.CaptureCallback() {
            private int frames;
            private java.lang.ref.WeakReference<android.hardware.camera2.CameraCaptureSession> sampledSession;
            private boolean warned;
            @Override
            public void onCaptureCompleted(android.hardware.camera2.CameraCaptureSession session,
                    android.hardware.camera2.CaptureRequest request, android.hardware.camera2.TotalCaptureResult result) {
                if (sampledSession == null || session != sampledSession.get()) {
                    sampledSession = new java.lang.ref.WeakReference<>(session);
                    frames = 0;
                    warned = false;
                }
                if (++frames != 8 && frames % 60 != 0) return;
                try {
                    sample(session, result);
                } catch (RuntimeException e) {
                    // Optional vendor metadata must never interrupt the recording callback.
                    if (!warned) FileLog.e(e);
                    warned = true;
                }
            }
            private void sample(android.hardware.camera2.CameraCaptureSession session,
                    android.hardware.camera2.TotalCaptureResult result) {
                String id = session.getDevice().getId();
                String active = Build.VERSION.SDK_INT >= 29
                        ? result.get(android.hardware.camera2.CaptureResult.LOGICAL_MULTI_CAMERA_ACTIVE_PHYSICAL_ID) : null;
                recordModes(id, result, active);
                if (Build.VERSION.SDK_INT >= 28) {
                    for (java.util.Map.Entry<String, android.hardware.camera2.CaptureResult> entry
                            : result.getPhysicalCameraResults().entrySet()) {
                        recordModes(entry.getKey(), entry.getValue(), null);
                    }
                }
            }
            private void recordModes(String id, android.hardware.camera2.CaptureResult result, String active) {
                Integer ois = result.get(android.hardware.camera2.CaptureResult.LENS_OPTICAL_STABILIZATION_MODE);
                Integer eis = result.get(android.hardware.camera2.CaptureResult.CONTROL_VIDEO_STABILIZATION_MODE);
                String status = api + " · OIS " + mode(ois) + " · EIS "
                        + (eis != null && Build.VERSION.SDK_INT >= 33 && eis ==
                                android.hardware.camera2.CaptureResult.CONTROL_VIDEO_STABILIZATION_MODE_PREVIEW_STABILIZATION
                                ? "PREVIEW" : mode(eis));
                if (active != null) status += app.heartgram.HeartGramLabels.tr(" · Активный модуль ID ", " · Active module ID ") + active;
                if (!status.equals(stabilization.put(id, status))) FileLog.d("Camera result " + id + " " + status);
            }
            private String mode(Integer value) {
                return value == null ? "?" : value == 0 ? "OFF" : value == 1 ? "ON" : "?" + value;
            }
        };
    }

    private static String opticalSupport(CameraCharacteristics info) {
        int[] modes = info.get(CameraCharacteristics.LENS_INFO_AVAILABLE_OPTICAL_STABILIZATION);
        if (modes == null || modes.length == 0) {
            return app.heartgram.HeartGramLabels.tr("OIS · нет данных", "OIS · unknown");
        }
        for (int mode : modes) {
            if (mode == android.hardware.camera2.CaptureRequest.LENS_OPTICAL_STABILIZATION_MODE_ON) {
                return app.heartgram.HeartGramLabels.tr("OIS · поддерживается", "OIS · supported");
            }
        }
        return app.heartgram.HeartGramLabels.tr("OIS · Android не сообщает о поддержке", "OIS · not advertised by Android");
    }

    private static String videoSupport(CameraCharacteristics info) {
        int[] modes = info.get(CameraCharacteristics.CONTROL_AVAILABLE_VIDEO_STABILIZATION_MODES);
        if (modes == null || modes.length == 0) {
            return app.heartgram.HeartGramLabels.tr("EIS · нет данных", "EIS · unknown");
        }
        boolean video = false, preview = false;
        for (int mode : modes) {
            if (mode == android.hardware.camera2.CaptureRequest.CONTROL_VIDEO_STABILIZATION_MODE_ON) video = true;
            if (Build.VERSION.SDK_INT >= 33 && mode ==
                    android.hardware.camera2.CaptureRequest.CONTROL_VIDEO_STABILIZATION_MODE_PREVIEW_STABILIZATION) preview = true;
        }
        if (!video && !preview) {
            return app.heartgram.HeartGramLabels.tr("EIS · Android не сообщает о поддержке", "EIS · not advertised by Android");
        }
        return "EIS · " + (video && preview ? "ON / PREVIEW" : preview ? "PREVIEW" : "ON")
                + app.heartgram.HeartGramLabels.tr(" (доступно)", " (advertised)");
    }

    public static String describe(Context context) {
        return describe(context, UserConfig.selectedAccount);
    }

    public static String describe(Context context, int currentAccount) {
        boolean roundEffects = MessagesController.getInstance(currentAccount).config.roundVideoEffectsEnabled.get();
        StringBuilder report = new StringBuilder(Build.MANUFACTURER).append(' ').append(Build.MODEL)
                .append(" · Android ").append(Build.VERSION.RELEASE).append(" (API ").append(Build.VERSION.SDK_INT).append(')')
                .append("\n\n").append(getString(R.string.OEChatsZoomSlider)).append(" · ")
                .append(getString(ChatsConfig.zoomSlider.Bool() ? R.string.OEChatsZoomHeartGram : R.string.OEChatsZoomTelegram))
                .append('\n').append(getString(roundEffects ? R.string.OECameraDiagnosticEffectsAvailable
                        : R.string.OECameraDiagnosticEffectsUnavailable));
        CameraManager manager = (CameraManager) context.getSystemService(Context.CAMERA_SERVICE);
        Set<String> standalone;
        try {
            standalone = manager == null ? Collections.emptySet() : new LinkedHashSet<>(Arrays.asList(manager.getCameraIdList()));
        } catch (CameraAccessException | RuntimeException e) {
            FileLog.e(e);
            return report.append("\n\n").append(formatString(R.string.OECameraDiagnosticReadError, e.getClass().getSimpleName())).toString();
        }
        if (standalone.isEmpty()) {
            return report.append("\n\n").append(getString(R.string.OECameraDiagnosticEmpty)).toString();
        }

        Map<String, CameraCharacteristics> cameras = new LinkedHashMap<>();
        Map<String, Set<String>> physicalIds = new LinkedHashMap<>();
        Map<String, String> errors = new LinkedHashMap<>();
        List<String> ids = new ArrayList<>(standalone);
        Set<String> discovered = new LinkedHashSet<>(standalone);
        for (int i = 0; i < ids.size(); i++) {
            String id = ids.get(i);
            try {
                CameraCharacteristics info = manager.getCameraCharacteristics(id);
                cameras.put(id, info);
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                    Set<String> modules = info.getPhysicalCameraIds();
                    physicalIds.put(id, modules);
                    for (String module : modules) {
                        if (discovered.add(module)) ids.add(module);
                    }
                }
            } catch (CameraAccessException | RuntimeException e) {
                FileLog.e(e);
                errors.put(id, e.getClass().getSimpleName());
            }
        }

        float reference = 0f;
        boolean logicalReference = false;
        boolean knownRearRange = false;
        List<String> supportsPointSix = new ArrayList<>();
        for (String id : standalone) {
            CameraCharacteristics info = cameras.get(id);
            if (info == null || facing(info) != CameraCharacteristics.LENS_FACING_BACK) continue;
            boolean logical = !physicalIds.getOrDefault(id, Collections.emptySet()).isEmpty();
            float tangent = CameraLensStops.halfFieldOfViewTangent(info);
            if (tangent > 0f && (reference == 0f || logical && !logicalReference)) {
                reference = tangent;
                logicalReference = logical;
            }
            Range<Float> range = zoomRange(info);
            if (range != null) {
                knownRearRange = true;
                if (range.contains(0.6f)) supportsPointSix.add(id);
            }
        }
        report.append("\n\n").append(formatString(R.string.OECameraDiagnosticDetected, standalone.size(), ids.size() - standalone.size()));
        report.append('\n').append(supportsPointSix.isEmpty()
                ? getString(knownRearRange ? R.string.OECameraDiagnosticPointSixUnavailable : R.string.OECameraDiagnosticPointSixUnknown)
                : formatString(R.string.OECameraDiagnosticPointSixAvailable, TextUtils.join(", ", supportsPointSix)));
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M
                && context.checkSelfPermission(Manifest.permission.CAMERA) != PackageManager.PERMISSION_GRANTED) {
            report.append('\n').append(getString(R.string.OECameraDiagnosticPermission));
        }

        NumberFormat numbers = NumberFormat.getNumberInstance();
        numbers.setMaximumFractionDigits(2);
        for (String id : ids) {
            String access = getString(standalone.contains(id) ? R.string.OECameraDiagnosticStandalone : R.string.OECameraDiagnosticPhysical);
            CameraCharacteristics info = cameras.get(id);
            report.append("\n\n").append(formatString(R.string.OECameraDiagnosticId, id)).append(" · ").append(access);
            String last = stabilization.get(id);
            if (last != null) report.append(app.heartgram.HeartGramLabels.tr(
                    "\nПоследний ответ камеры · ", "\nLast camera result · ")).append(last);
            if (info == null) {
                report.append('\n').append(formatString(R.string.OECameraDiagnosticReadError, errors.get(id)));
                continue;
            }
            Set<String> modules = physicalIds.getOrDefault(id, Collections.emptySet());
            float tangent = CameraLensStops.halfFieldOfViewTangent(info);
            float ratio = tangent > 0f ? reference / tangent : 0f;
            report.append('\n').append(getString(cameraLabel(facing(info), !modules.isEmpty(), ratio)));
            if (facing(info) == CameraCharacteristics.LENS_FACING_BACK && ratio > 0f && modules.isEmpty()) {
                report.append(" · ").append(formatString(R.string.OECameraDiagnosticOpticalRatio, numbers.format(ratio)));
            }
            if (!modules.isEmpty()) {
                report.append('\n').append(formatString(R.string.OECameraDiagnosticModules, TextUtils.join(", ", modules)));
            }
            Range<Float> range = zoomRange(info);
            if (range != null) {
                report.append('\n').append(formatString(R.string.OECameraDiagnosticZoom, numbers.format(range.getLower()), numbers.format(range.getUpper())));
            }
            report.append('\n').append(opticalSupport(info));
            report.append('\n').append(videoSupport(info));
            Float digitalZoom = info.get(CameraCharacteristics.SCALER_AVAILABLE_MAX_DIGITAL_ZOOM);
            if (digitalZoom != null) {
                report.append('\n').append(formatString(R.string.OECameraDiagnosticDigitalZoom, numbers.format(digitalZoom)));
            }
            float[] focal = info.get(CameraCharacteristics.LENS_INFO_AVAILABLE_FOCAL_LENGTHS);
            if (focal != null && focal.length > 0) {
                List<String> values = new ArrayList<>(focal.length);
                for (float length : focal) values.add(numbers.format(length));
                report.append('\n').append(formatString(R.string.OECameraDiagnosticFocal, TextUtils.join(" / ", values)));
            }
            Rect sensor = info.get(CameraCharacteristics.SENSOR_INFO_ACTIVE_ARRAY_SIZE);
            if (sensor != null) {
                report.append('\n').append(formatString(R.string.OECameraDiagnosticSensor, sensor.width(), sensor.height()));
            }
        }
        return report.toString();
    }

    private static int facing(CameraCharacteristics info) {
        Integer facing = info.get(CameraCharacteristics.LENS_FACING);
        return facing != null ? facing : -1;
    }

    private static Range<Float> zoomRange(CameraCharacteristics info) {
        return Build.VERSION.SDK_INT >= Build.VERSION_CODES.R ? info.get(CameraCharacteristics.CONTROL_ZOOM_RATIO_RANGE) : null;
    }

    private static int cameraLabel(int facing, boolean logical, float ratio) {
        if (facing == CameraCharacteristics.LENS_FACING_FRONT) return R.string.OECameraDiagnosticFront;
        if (facing == CameraCharacteristics.LENS_FACING_EXTERNAL) return R.string.OECameraDiagnosticExternal;
        if (facing != CameraCharacteristics.LENS_FACING_BACK) return R.string.OECameraDiagnosticUnknown;
        if (logical) return R.string.OECameraDiagnosticLogical;
        if (ratio <= 0f) return R.string.OECameraDiagnosticRear;
        if (ratio < 0.8f) return R.string.OECameraDiagnosticUltrawide;
        if (ratio >= 1.45f) return R.string.OECameraDiagnosticTelephoto;
        return R.string.OECameraDiagnosticWide;
    }
}
