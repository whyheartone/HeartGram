package org.telegram.messenger;

import android.app.job.JobInfo;
import android.app.job.JobParameters;
import android.app.job.JobScheduler;
import android.app.job.JobService;
import android.content.ComponentName;
import android.content.Context;

public class PushNetworkRecoveryJob extends JobService {
    private static final int JOB_ID = 1019;
    private JobParameters activeJob;

    static void schedule(Context context) {
        JobScheduler scheduler = context.getSystemService(JobScheduler.class);
        if (scheduler == null) {
            return;
        }
        for (JobInfo pending : scheduler.getAllPendingJobs()) {
            if (pending.getId() == JOB_ID) {
                return;
            }
        }
        JobInfo job = new JobInfo.Builder(JOB_ID, new ComponentName(context, PushNetworkRecoveryJob.class))
                .setRequiredNetworkType(JobInfo.NETWORK_TYPE_ANY)
                .build();
        if (scheduler.schedule(job) == JobScheduler.RESULT_SUCCESS) {
            MessagesController.getGlobalNotificationsSettings().edit()
                    .putLong("lastPushRecoveryJobScheduled", System.currentTimeMillis()).apply();
        }
    }

    static void cancel(Context context) {
        JobScheduler scheduler = context.getSystemService(JobScheduler.class);
        if (scheduler != null) {
            scheduler.cancel(JOB_ID);
        }
    }

    @Override
    public boolean onStartJob(JobParameters params) {
        ApplicationLoader.postInitApplication();
        activeJob = params;
        MessagesController.getGlobalNotificationsSettings().edit()
                .putLong("lastPushRecoveryJobStart", System.currentTimeMillis()).apply();
        Utilities.stageQueue.postRunnable(() -> {
            try {
                ApplicationLoader.syncBackgroundPush("job");
            } finally {
                AndroidUtilities.runOnUIThread(() -> {
                    if (activeJob == params) {
                        activeJob = null;
                        jobFinished(params, false);
                    }
                });
            }
        });
        return true;
    }

    @Override
    public boolean onStopJob(JobParameters params) {
        activeJob = null;
        return ApplicationLoader.shouldRunPushService();
    }
}
