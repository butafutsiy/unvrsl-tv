package com.altvos;

import android.app.job.*;
import android.content.ComponentName;
import android.content.Context;
import android.os.Handler;
import android.os.Looper;
import java.util.concurrent.TimeUnit;

public final class UpdateJob extends JobService {
    private static final int ID = 913;
    private Thread worker;

    static void schedule(Context context) {
        JobScheduler scheduler = context.getSystemService(JobScheduler.class);
        if (scheduler != null && scheduler.getPendingJob(ID) == null) {
            scheduler.schedule(new JobInfo.Builder(ID, new ComponentName(context, UpdateJob.class))
                    .setRequiredNetworkType(JobInfo.NETWORK_TYPE_ANY)
                    .setPeriodic(TimeUnit.DAYS.toMillis(1)).build());
        }
    }

    @Override public boolean onStartJob(JobParameters params) {
        Handler main = new Handler(Looper.getMainLooper());
        worker = new Thread(() -> {
            Thread current = Thread.currentThread();
            try {
                String json = GithubRelease.latest();
                GithubRelease release = new GithubRelease(json);
                String installed = getPackageManager().getPackageInfo(getPackageName(), 0).versionName;
                boolean available = UpdatePolicy.newer(release.version, installed);
                main.post(() -> {
                    if (worker != current) return;
                    getSharedPreferences("updates", MODE_PRIVATE).edit()
                            .putString("pending", available ? json : null).apply();
                    worker = null;
                    jobFinished(params, false);
                });
            } catch (Exception error) {
                main.post(() -> {
                    if (worker != current) return;
                    worker = null;
                    jobFinished(params, false);
                });
            }
        }, "altvos-release");
        worker.start();
        return true;
    }

    @Override public boolean onStopJob(JobParameters params) {
        if (worker != null) worker.interrupt();
        worker = null;
        return true;
    }
}
