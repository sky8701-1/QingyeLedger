package io.leaf.bills;

import android.app.job.JobInfo;
import android.app.job.JobParameters;
import android.app.job.JobScheduler;
import android.app.job.JobService;
import android.content.BroadcastReceiver;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.os.SystemClock;
import android.service.notification.NotificationListenerService;

/** System callbacks and the UI call these methods on the main thread. */
public final class SamplerHealth extends JobService {
    private static final int JOB = 71204;
    private static long lastRequest = -1;
    private static Runnable deferred;

    private static SharedPreferences times(Context c) {
        return c.getSharedPreferences("sampler_health", Context.MODE_PRIVATE);
    }

    static long last(Context c, String event) { return times(c).getLong(event, 0); }

    static void record(Context c, String event, long time) {
        times(c).edit().putLong(event, time).apply();
    }

    static boolean scheduled(Context c) {
        try {
            return c.getSystemService(JobScheduler.class).getPendingJob(JOB) != null;
        } catch (RuntimeException unavailable) {
            return false;
        }
    }

    private static void schedule(Context c, boolean active) {
        try {
            JobScheduler jobs = c.getSystemService(JobScheduler.class);
            if (!active) {
                jobs.cancel(JOB);
            } else if (jobs.getPendingJob(JOB) == null) {
                // Do not replace an existing job on every connection or UI visit.
                jobs.schedule(new JobInfo.Builder(JOB, new ComponentName(c, SamplerHealth.class))
                    .setPersisted(true).setPeriodic(Recovery.PERIOD).build());
            }
        } catch (RuntimeException unavailable) {
            // The listener still works. The UI queries the scheduler for the actual state.
        }
    }

    private static void cancelDeferred() {
        if (deferred != null) SamplerStore.UI.removeCallbacks(deferred);
        deferred = null;
    }

    static void stopped(Context c) {
        cancelDeferred();
        schedule(c, false);
        SamplerForeground.stop();
        SamplerStatus.update(c);
    }

    static void check(Context context) {
        Context app = context.getApplicationContext();
        SamplerStore store = SamplerStore.get(app);
        store.checkPermission();
        if (!store.enabled()) {
            stopped(app);
            return;
        }
        schedule(app, true);
        inspect(app, store);
    }

    private static void inspect(Context app, SamplerStore store) {
        cancelDeferred();
        record(app, "checked", System.currentTimeMillis());
        long now = SystemClock.elapsedRealtime();
        long delay = Recovery.waitMillis(store.enabled(), store.allowed(), SamplerListener.connected(), lastRequest, now);
        if (delay == 0) {
            lastRequest = now;
            try {
                NotificationListenerService.requestRebind(new ComponentName(app, SamplerListener.class));
                record(app, "requested", System.currentTimeMillis());
                SamplerForeground.afterRebind();
            } catch (RuntimeException unavailable) {
                // A request can be rejected. Only onListenerConnected marks the service ready.
                store.checkPermission();
            }
        } else if (delay > 0) {
            // At most one coalesced retry. This timer does not wake the phone.
            deferred = () -> check(app);
            SamplerStore.UI.postDelayed(deferred, delay);
        }
        SamplerStatus.update(app);
        store.changed();
    }

    @Override public boolean onStartJob(JobParameters params) {
        Context app = getApplicationContext();
        record(app, "periodic", System.currentTimeMillis());
        SamplerStore store = SamplerStore.get(app);
        store.checkPermission();
        if (store.enabled()) inspect(app, store);
        else stopped(app);
        return false;
    }

    @Override public boolean onStopJob(JobParameters params) { return false; }

    public static final class Startup extends BroadcastReceiver {
        @Override public void onReceive(Context context, Intent intent) {
            if (Intent.ACTION_BOOT_COMPLETED.equals(intent.getAction())
                    || Intent.ACTION_MY_PACKAGE_REPLACED.equals(intent.getAction())) {
                if (SamplerStore.get(context).enabled()) check(context);
            }
        }
    }
}
