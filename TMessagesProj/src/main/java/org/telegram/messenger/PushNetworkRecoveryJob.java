package org.telegram.messenger;

import android.app.job.JobInfo;
import android.app.job.JobParameters;
import android.app.job.JobScheduler;
import android.app.job.JobService;
import android.content.ComponentName;
import android.content.Context;

import java.util.HashSet;
import java.util.Set;

public class PushNetworkRecoveryJob extends JobService {
    private static final int JOB_ID = 1019;
    private static final int RESUME_JOB_ID = 1021;
    private static final int PERIODIC_JOB_ID = 1020;
    private final Set<JobParameters> activeJobs = new HashSet<>();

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

    // Arm before losing the process. A network-loss callback might never arrive.
    static void armOnPause(Context context) {
        if (!ApplicationLoader.shouldRunPushService() && !ApplicationLoader.hasBackgroundPushAccount()) return;
        if (!ApplicationLoader.hasDefaultNetwork()) {
            schedule(context);
            return;
        }
        JobScheduler scheduler = context.getSystemService(JobScheduler.class);
        if (scheduler == null) return;
        for (JobInfo pending : scheduler.getAllPendingJobs()) {
            if (pending.getId() == RESUME_JOB_ID || pending.getId() == JOB_ID) return;
        }
        JobInfo job = new JobInfo.Builder(RESUME_JOB_ID, new ComponentName(context, PushNetworkRecoveryJob.class))
                .setMinimumLatency(10 * 60_000L)
                .setRequiredNetworkType(JobInfo.NETWORK_TYPE_ANY)
                .setPersisted(true)
                .build();
        PushDiagnostics.record("Background network check armed=" + (scheduler.schedule(job) == JobScheduler.RESULT_SUCCESS));
    }

    static void schedulePeriodic(Context context) {
        JobScheduler scheduler = context.getSystemService(JobScheduler.class);
        if (scheduler == null) {
            return;
        }
        for (JobInfo pending : scheduler.getAllPendingJobs()) {
            if (pending.getId() == PERIODIC_JOB_ID) {
                return;
            }
        }
        JobInfo job = new JobInfo.Builder(PERIODIC_JOB_ID, new ComponentName(context, PushNetworkRecoveryJob.class))
                .setRequiredNetworkType(JobInfo.NETWORK_TYPE_ANY)
                .setPeriodic(15 * 60 * 1000L)
                .setPersisted(true)
                .build();
        if (scheduler.schedule(job) == JobScheduler.RESULT_SUCCESS) {
            MessagesController.getGlobalNotificationsSettings().edit()
                    .putLong("lastPushPeriodicJobScheduled", System.currentTimeMillis()).apply();
        }
    }

    static void cancel(Context context) {
        JobScheduler scheduler = context.getSystemService(JobScheduler.class);
        if (scheduler != null) {
            scheduler.cancel(JOB_ID);
            scheduler.cancel(RESUME_JOB_ID);
            scheduler.cancel(PERIODIC_JOB_ID);
        }
    }

    @Override
    public boolean onStartJob(JobParameters params) {
        ApplicationLoader.postInitApplication();
        activeJobs.add(params);
        PushDiagnostics.record("Network job started: " + params.getJobId());
        MessagesController.getGlobalNotificationsSettings().edit()
                .putLong("lastPushRecoveryJobStart", System.currentTimeMillis()).apply();
        Utilities.stageQueue.postRunnable(() -> {
            ApplicationLoader.syncBackgroundPush(params.getJobId() == PERIODIC_JOB_ID ? "periodic-job"
                    : params.getJobId() == RESUME_JOB_ID ? "resume-job" : "job");
        });
        // A network request is asynchronous. Keep the job alive through the Wi-Fi/VPN handoff,
        // and retry once after it has had a chance to establish the default route.
        AndroidUtilities.runOnUIThread(() -> {
            if (activeJobs.contains(params)) ApplicationLoader.catchUpBackgroundPush("job-retry");
        }, 10_000L);
        AndroidUtilities.runOnUIThread(() -> {
            if (activeJobs.remove(params)) jobFinished(params, false);
        }, 30_000L);
        return true;
    }

    @Override
    public boolean onStopJob(JobParameters params) {
        activeJobs.remove(params);
        PushDiagnostics.record("Network job stopped: " + params.getJobId());
        return ApplicationLoader.shouldRunPushService() || ApplicationLoader.hasBackgroundPushAccount();
    }
}
