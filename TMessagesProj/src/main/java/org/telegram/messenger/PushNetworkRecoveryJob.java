package org.telegram.messenger;

import android.app.job.JobInfo;
import android.app.job.JobParameters;
import android.app.job.JobScheduler;
import android.app.job.JobService;
import android.content.ComponentName;
import android.content.Context;
import android.os.SystemClock;

import java.util.concurrent.ConcurrentHashMap;

public class PushNetworkRecoveryJob extends JobService {
    private static final int JOB_ID = 1019;
    private static final int RESUME_JOB_ID = 1021;
    private static final int PERIODIC_JOB_ID = 1020;
    // Stop callbacks may arrive in a different parcel. The job ID identifies the
    // stopped request; the original parameters distinguish old queued work from a restart.
    private final ConcurrentHashMap<Integer, JobParameters> activeJobs = new ConcurrentHashMap<>();

    static void schedule(Context context) {
        enqueue(context, JOB_ID);
    }

    // Arm before losing the process. A network-loss callback might never arrive.
    static void armOnPause(Context context) {
        if (!ApplicationLoader.shouldRunPushService() && !ApplicationLoader.hasBackgroundPushAccount()) return;
        enqueue(context, ApplicationLoader.hasDefaultNetwork() ? RESUME_JOB_ID : JOB_ID);
    }

    static void schedulePeriodic(Context context) {
        enqueue(context, PERIODIC_JOB_ID);
    }

    // Network callbacks and onPause use different queues. Don't replace an active job
    // or enumerate unrelated jobs on every network change. getPendingJob is API 24+.
    private static synchronized void enqueue(Context context, int id) {
        try {
            JobScheduler scheduler = context.getSystemService(JobScheduler.class);
            if (scheduler == null || scheduler.getPendingJob(id) != null) return;
            if (id == RESUME_JOB_ID && scheduler.getPendingJob(JOB_ID) != null) return;

            JobInfo.Builder builder = new JobInfo.Builder(id, new ComponentName(context, PushNetworkRecoveryJob.class))
                    .setRequiredNetworkType(JobInfo.NETWORK_TYPE_ANY);
            if (id == PERIODIC_JOB_ID) {
                builder.setPeriodic(15 * 60_000L).setPersisted(true);
            } else if (id == RESUME_JOB_ID) {
                builder.setMinimumLatency(10 * 60_000L).setPersisted(true);
            }
            if (scheduler.schedule(builder.build()) != JobScheduler.RESULT_SUCCESS) {
                PushDiagnostics.record("Network job rejected: " + id);
                return;
            }
            String key = id == PERIODIC_JOB_ID ? "lastPushPeriodicJobScheduled" : "lastPushRecoveryJobScheduled";
            MessagesController.getGlobalNotificationsSettings().edit()
                    .putLong(key, System.currentTimeMillis()).apply();
            if (id == RESUME_JOB_ID) PushDiagnostics.record("Background network check armed");
        } catch (RuntimeException e) {
            PushDiagnostics.record("Network job " + id + " unavailable: " + e.getClass().getSimpleName());
        }
    }

    static synchronized void cancel(Context context) {
        try {
            JobScheduler scheduler = context.getSystemService(JobScheduler.class);
            if (scheduler == null) return;
            scheduler.cancel(JOB_ID);
            scheduler.cancel(RESUME_JOB_ID);
            scheduler.cancel(PERIODIC_JOB_ID);
        } catch (RuntimeException e) {
            PushDiagnostics.record("Network job cancellation failed: " + e.getClass().getSimpleName());
        }
    }

    private static boolean enabled() {
        return ApplicationLoader.shouldRunPushService() || ApplicationLoader.hasBackgroundPushAccount();
    }

    @Override
    public boolean onStartJob(JobParameters params) {
        ApplicationLoader.postInitApplication();
        if (!enabled()) {
            cancel(this);
            return false;
        }
        if (!ApplicationLoader.mainInterfacePaused && ApplicationLoader.isScreenOn) return false;
        activeJobs.put(params.getJobId(), params);
        long started = SystemClock.elapsedRealtime();
        PushDiagnostics.record("Network job started: " + params.getJobId());
        MessagesController.getGlobalNotificationsSettings().edit()
                .putLong("lastPushRecoveryJobStart", System.currentTimeMillis()).apply();
        Utilities.stageQueue.postRunnable(() -> {
            if (activeJobs.get(params.getJobId()) != params) return;
            ApplicationLoader.syncBackgroundPush(params.getJobId() == PERIODIC_JOB_ID ? "periodic-job"
                    : params.getJobId() == RESUME_JOB_ID ? "resume-job" : "job");
        });
        // Only retry accounts that have not completed a background difference since
        // this job began. Check ownership on the worker, not before posting to it.
        Utilities.stageQueue.postRunnable(() -> {
            if (activeJobs.get(params.getJobId()) == params) ApplicationLoader.syncBackgroundPush("job-retry", started);
        }, 10_000L);
        AndroidUtilities.runOnUIThread(() -> {
            if (!activeJobs.remove(params.getJobId(), params)) return;
            boolean lostNetwork = params.getJobId() != PERIODIC_JOB_ID && enabled() && !ApplicationLoader.hasDefaultNetwork();
            jobFinished(params, lostNetwork);
        }, 30_000L);
        return true;
    }

    @Override
    public boolean onStopJob(JobParameters params) {
        activeJobs.remove(params.getJobId());
        PushDiagnostics.record("Network job stopped: " + params.getJobId());
        return params.getJobId() != PERIODIC_JOB_ID && enabled();
    }
}
