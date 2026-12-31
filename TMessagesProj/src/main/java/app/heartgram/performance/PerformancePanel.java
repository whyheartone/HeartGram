package app.heartgram.performance;

import static app.heartgram.HeartGramLabels.tr;
import static org.telegram.messenger.LocaleController.getString;

import android.app.Activity;
import android.content.ClipData;
import android.content.Intent;
import android.net.Uri;

import androidx.core.content.FileProvider;

import org.telegram.messenger.BuildConfig;
import org.telegram.messenger.R;
import org.telegram.ui.ActionBar.AlertDialog;
import org.telegram.ui.ActionBar.BaseFragment;
import org.telegram.ui.Components.BulletinFactory;

import java.io.File;
import java.util.Locale;

public final class PerformancePanel {
    private PerformancePanel() {}

    public static String title() {
        return tr("Производительность", "Performance");
    }

    public static void show(BaseFragment fragment) {
        Activity activity = fragment.getParentActivity();
        if (activity == null) return;
        if (PerformanceSession.saving()) {
            notify(fragment, tr("Сохраняем отчёт…", "Saving report…"));
            return;
        }
        AlertDialog.Builder dialog = new AlertDialog.Builder(activity, fragment.getResourceProvider());
        dialog.setTitle(title());
        if (PerformanceSession.running()) {
            long seconds = PerformanceSession.seconds();
            String time = String.format(Locale.US, "%d:%02d", seconds / 60, seconds % 60);
            dialog.setMessage(tr("Идёт замер · ", "Recording · ") + time +
                    tr(" из 10:00\nВ фоне замер приостанавливается. Чтобы завершить замер, поделись отчётом или сохрани его здесь.",
                            " of 10:00\nRecording pauses in the background. Share or save the report to finish."));
            dialog.setItems(new String[]{tr("Поделиться отчётом", "Stop and share"), tr("Только сохранить", "Stop and save")},
                    new int[]{R.drawable.msg_share, R.drawable.msg_check}, (d, index) -> PerformanceSession.stop(file -> {
                        if (fragment.isPaused() || fragment.getParentActivity() == null) return;
                        if (file == null) notify(fragment, tr("Не удалось сохранить отчёт", "Could not save report"));
                        else if (index == 0) share(fragment, file);
                        else notify(fragment, tr("Отчёт сохранён", "Report saved"));
                    }));
        } else {
            File previous = PerformanceSession.lastReport();
            dialog.setMessage(tr(
                    "Включи замер, повтори подвисание и вернись сюда. Запись остановится через 10 минут.\n\nВ отчёте будут модель устройства, экраны, время кадров и вызовы кода. Содержимое чатов не записывается. Файл остаётся на устройстве до отправки.",
                    "Start recording, reproduce the slowdown and return here. Recording stops after 10 minutes.\n\nThe report includes the device model, screens, frame timings and code paths. Chat contents are excluded. The file stays on this device until you share it.")
                    + (previous == null ? "" : tr("\n\nНовый замер заменит прошлый отчёт.", "\n\nA new recording replaces the previous report.")));
            dialog.setItems(new String[]{tr("Начать замер", "Start recording"),
                            previous == null ? null : tr("Поделиться отчётом", "Share report"),
                            previous == null ? null : tr("Удалить отчёт", "Delete report")},
                    new int[]{R.drawable.msg_speed, R.drawable.msg_share, R.drawable.msg_delete}, (d, index) -> {
                        if (index == 0) {
                            PerformanceSession.start(activity);
                            notify(fragment, tr("Замер начался. Вернись сюда после подвисания.", "Recording started. Return here after a slowdown."));
                        } else if (index == 1) {
                            share(fragment, previous);
                        } else {
                            new AlertDialog.Builder(activity, fragment.getResourceProvider())
                                    .setTitle(tr("Удалить отчёт?", "Delete report?"))
                                    .setNegativeButton(getString(R.string.Cancel), null)
                                    .setPositiveButton(getString(R.string.Delete), (confirm, which) -> {
                                        PerformanceSession.deleteReports();
                                        notify(fragment, PerformanceSession.lastReport() == null
                                                ? tr("Отчёт удалён", "Report deleted")
                                                : tr("Не удалось удалить отчёт", "Could not delete report"));
                                    }).show();
                        }
                    });
        }
        dialog.setNegativeButton(getString(R.string.Cancel), null);
        fragment.showDialog(dialog.create());
    }

    private static void share(BaseFragment fragment, File report) {
        Activity activity = fragment.getParentActivity();
        if (activity == null || activity.isFinishing()) return;
        if (report != null && report.isFile()) {
            try {
                Uri uri = FileProvider.getUriForFile(activity, BuildConfig.APPLICATION_ID + ".provider", report);
                Intent send = new Intent(Intent.ACTION_SEND).setType("text/plain");
                send.putExtra(Intent.EXTRA_STREAM, uri);
                send.setClipData(ClipData.newRawUri("HeartGram", uri));
                send.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
                activity.startActivity(Intent.createChooser(send, tr("Поделиться отчётом", "Share report")));
                return;
            } catch (RuntimeException ignored) {
                // The user can retry with the saved file.
            }
        }
        notify(fragment, tr("Не удалось открыть отчёт", "Could not open report"));
    }

    private static void notify(BaseFragment fragment, String text) {
        BulletinFactory.of(fragment).createSimpleBulletin(R.raw.info, text).show();
    }
}
