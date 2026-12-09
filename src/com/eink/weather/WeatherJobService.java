package com.eink.weather;

import android.app.job.JobInfo;
import android.app.job.JobParameters;
import android.app.job.JobScheduler;
import android.app.job.JobService;
import android.content.ComponentName;
import android.content.Context;

import org.json.JSONObject;

public class WeatherJobService extends JobService {
    public static final int JOB_ID = 1001;

    public static void schedule(Context ctx) {
        JobScheduler js = (JobScheduler) ctx.getSystemService(Context.JOB_SCHEDULER_SERVICE);
        if (js == null) return;
        JSONObject cfg = WeatherRepository.getConfig(ctx);
        double hrs = cfg.optDouble("refreshHours", 1.5);
        if (hrs <= 0) {
            js.cancel(JOB_ID);
            return;
        }
        long intervalMs = Math.max(WeatherRepository.MIN_REFRESH_COOLDOWN_MS, (long) (hrs * 3600000.0));
        JobInfo info = new JobInfo.Builder(JOB_ID, new ComponentName(ctx, WeatherJobService.class))
            .setRequiredNetworkType(JobInfo.NETWORK_TYPE_ANY)
            .setPeriodic(intervalMs)
            .setPersisted(true)
            .build();
        js.schedule(info);
    }

    @Override
    public boolean onStartJob(final JobParameters params) {
        new Thread(() -> {
            try {
                if (WeatherRepository.isCacheStale(getApplicationContext(), false)) {
                    WeatherRepository.FetchResult res = WeatherRepository.fetchAndCache(getApplicationContext());
                    if (res.ok && res.data != null) {
                        JSONObject cfg = WeatherRepository.getConfig(getApplicationContext());
                        if (cfg.optBoolean("autoLockscreen", false)) {
                            try {
                                LockscreenRenderer.renderAndSetLockscreen(getApplicationContext(), res.data, true);
                            } catch (Exception ignored) {}
                        }
                        WeatherWidget4x1Provider.updateAll(getApplicationContext());
                        WeatherWidget4x2Provider.updateAll(getApplicationContext());
                    }
                }
            } finally {
                jobFinished(params, false);
            }
        }).start();
        return true;
    }

    @Override
    public boolean onStopJob(JobParameters params) {
        return true;
    }
}
