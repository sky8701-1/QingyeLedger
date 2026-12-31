package io.leaf.bills;

import android.app.NotificationManager;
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

/** Connection maintenance runs on the main thread, independently of WebDAV and diagnostics. */
public final class CaptureHealth extends JobService {
    private static final int JOB = 71205;
    private static long lastRequest = -1;
    private static int retries;
    private static Runnable deferred;

    static boolean allowed(Context c) {
        return c.getSystemService(NotificationManager.class)
            .isNotificationListenerAccessGranted(new ComponentName(c, Capture.class));
    }

    static boolean enabled(Context c) {
        return NotificationPreferences.captureEnabled(Vault.info(c)) && allowed(c);
    }

    static void setEnabled(Context c, boolean active) {
        NotificationPreferences.setCaptureEnabled(Vault.info(c), active);
        check(c);
    }

    static long window(Context c) {
        return Vault.info(c).getLong("capture_since", 0);
    }

    static void reviewingAccess(Context c) {
        // An off/on cycle in system settings can complete without an observed disconnect.
        Vault.info(c).edit().putBoolean("capture_reviewing_access", true).apply();
    }

    static void resume(Context c) {
        inspect(c.getApplicationContext(), false, true);
    }

    static long last(Context c, String event) {
        return c.getSharedPreferences("capture_health", MODE_PRIVATE).getLong(event, 0);
    }

    static void record(Context c, String event, long time) {
        c.getSharedPreferences("capture_health", MODE_PRIVATE).edit().putLong(event, time).apply();
    }

    static void changed() {
        Monitor monitor = Diagnostics.observer.get();
        if (monitor != null) monitor.stateChanged();
    }

    static boolean scheduled(Context c) {
        try {
            return c.getSystemService(JobScheduler.class).getPendingJob(JOB) != null;
        } catch (RuntimeException unavailable) {
            return false;
        }
    }

    private static void schedule(Context app, boolean enabled) {
        try {
            JobScheduler jobs = app.getSystemService(JobScheduler.class);
            if (!enabled) {
                if (jobs.getPendingJob(JOB) != null) jobs.cancel(JOB);
            } else if (jobs.getPendingJob(JOB) == null) {
                jobs.schedule(new JobInfo.Builder(JOB, new ComponentName(app, CaptureHealth.class))
                    .setPersisted(true).setPeriodic(Recovery.PERIOD).build());
            }
        } catch (RuntimeException unavailable) {
            // Ordinary listener callbacks can still work without a scheduled check.
        }
    }

    static void check(Context c) {
        inspect(c.getApplicationContext(), false, false);
    }

    private static void inspect(Context app, boolean fromJob, boolean resumed) {
        if (deferred != null) Diagnostics.UI.removeCallbacks(deferred);
        deferred = null;
        boolean enabled = enabled(app);
        if (!fromJob || !enabled) schedule(app, enabled);
        SharedPreferences prefs = Vault.info(app);
        boolean reviewed = resumed && prefs.getBoolean("capture_reviewing_access", false);
        if (!enabled) {
            if (window(app) != 0 || reviewed)
                prefs.edit().remove("capture_since").remove("capture_reviewing_access").apply();
            retries = 0;
            CaptureForeground.stop(app);
        } else {
            // Upgrades, newly granted access and resume after a pause start a fresh recovery window.
            long prior = window(app);
            long start = CapturePolicy.window(prior, reviewed, System.currentTimeMillis());
            if (start != prior || reviewed)
                prefs.edit().putLong("capture_since", start).remove("capture_reviewing_access").apply();
            if (Capture.connected) retries = 0;
            else request(app);
            CaptureForeground.refresh();
        }
        changed();
    }

    private static void request(Context app) {
        long now = SystemClock.elapsedRealtime();
        long delay = Recovery.waitMillis(true, true, false, lastRequest, now);
        if (delay > 0) {
            deferred = () -> check(app);
        } else {
            lastRequest = now;
            try {
                NotificationListenerService.requestRebind(new ComponentName(app, Capture.class));
                record(app, "requested", System.currentTimeMillis());
            } catch (RuntimeException rejected) {
                record(app, "rejected", System.currentTimeMillis());
            }
            if (!CaptureForeground.active()) return;
            delay = Recovery.retryDelay(retries);
            if (delay < 0) return;
            retries++;
            CapturePolicy.Session origin = CaptureForeground.session();
            deferred = () -> {
                if (origin == CaptureForeground.session()) check(app);
            };
        }
        Diagnostics.UI.postDelayed(deferred, delay);
    }

    static void foregroundStarted(Context c) {
        retries = 0;
        check(c);
    }

    @Override public boolean onStartJob(JobParameters params) {
        Context app = getApplicationContext();
        record(app, "periodic", System.currentTimeMillis());
        inspect(app, true, false);
        return false;
    }

    @Override public boolean onStopJob(JobParameters params) { return false; }

    public static final class Startup extends BroadcastReceiver {
        @Override public void onReceive(Context context, Intent intent) {
            if (Intent.ACTION_BOOT_COMPLETED.equals(intent.getAction())
                    || Intent.ACTION_MY_PACKAGE_REPLACED.equals(intent.getAction())) check(context);
        }
    }
}
